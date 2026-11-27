package app.revanced.patches.youtube.ad.ytdead

import app.revanced.patcher.extensions.addInstructions
import app.revanced.patcher.extensions.getInstruction
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patches.all.misc.resources.addResources
import app.revanced.patches.all.misc.resources.addResourcesPatch
import app.revanced.patches.shared.misc.settings.preference.SwitchPreference
import app.revanced.patches.youtube.misc.extension.sharedExtensionPatch
import app.revanced.patches.youtube.misc.settings.PreferenceScreen
import app.revanced.patches.youtube.misc.settings.settingsPatch
import app.revanced.util.getReference
import app.revanced.util.indexOfFirstInstructionOrThrow
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val EXTENSION_CLASS_DESCRIPTOR =
    "Lapp/revanced/extension/ytdead/YTDeadAdBlockingPatch;"

/**
 * Adds YTDead's extension code (extensions/ytdead) on top of ReVanced's YouTube extension.
 *
 * It has a file name of its own, and the patch's settings strings are added in code rather than
 * through the shared strings file, because ReVanced Manager can load this bundle and ReVanced's
 * official bundle together; resources with the same name then come from the official bundle.
 */
private val ytdeadExtensionPatch = bytecodePatch {
    dependsOn(sharedExtensionPatch)

    extendWith("extensions/ytdead.rve")
}

/**
 * YTDead's network layer of ad blocking (app/src/main/assets/extensions/tweaks/background.js),
 * brought to the YouTube app: requests to ad servers, ad-break and mid-roll lookups, ad
 * tracking pings and server-stitched ad streams are cancelled before they leave the app.
 *
 * YTDead's other layers already exist as ReVanced patches and are left to them:
 * removing ad data from responses ("Video ads"), ad renderers in feeds and search
 * ("Hide ads"), and skipping ads that still play (not needed once the ads never load).
 */
@Suppress("unused")
val ytdeadAdBlockingPatch = bytecodePatch(
    name = "YTDead ad blocking",
    description = "Blocks ad servers, ad-break lookups, ad tracking pings and stitched ad streams " +
        "the way YTDead does. Use together with the Video ads and Hide ads patches.",
) {
    dependsOn(
        ytdeadExtensionPatch,
        settingsPatch,
        addResourcesPatch,
    )

    compatibleWith(
        "com.google.android.youtube"(
            "20.14.43",
            "20.21.37",
            "20.26.46",
            "20.31.42",
            "20.37.48",
            "20.40.45",
        ),
    )

    apply {
        addResources(
            name = "revanced_ytdead_block_ad_requests_title",
            value = "Block ad requests (YTDead)",
        )
        addResources(
            name = "revanced_ytdead_block_ad_requests_summary_on",
            value = "Ad servers, ad-break lookups and ad tracking are blocked",
        )
        addResources(
            name = "revanced_ytdead_block_ad_requests_summary_off",
            value = "Ad servers, ad-break lookups and ad tracking are allowed",
        )

        PreferenceScreen.ADS.addPreferences(
            SwitchPreference("revanced_ytdead_block_ad_requests"),
        )

        cronetUrlRequestConstructorMethod.apply {
            // The first String stored by the constructor is the request URL
            // (the same field ReVanced's Cronet image URL hook reads).
            val urlIndex = indexOfFirstInstructionOrThrow {
                opcode == Opcode.IPUT_OBJECT &&
                    getReference<FieldReference>()?.type == "Ljava/lang/String;"
            }
            val urlRegister = getInstruction<TwoRegisterInstruction>(urlIndex).registerA

            addInstructions(
                urlIndex,
                """
                    invoke-static/range { v$urlRegister .. v$urlRegister }, $EXTENSION_CLASS_DESCRIPTOR->filterUrl(Ljava/lang/String;)Ljava/lang/String;
                    move-result-object v$urlRegister
                """,
            )
        }
    }
}
