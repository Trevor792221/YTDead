package app.revanced.patches.youtube.ad.ytdead

import app.revanced.patcher.*
import app.revanced.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.AccessFlags

internal const val CRONET_URL_REQUEST_CLASS = "Lorg/chromium/net/impl/CronetUrlRequest;"

/**
 * The constructor of Cronet's request class. Every request YouTube makes through Cronet
 * (InnerTube calls, pings, images, video streams) passes its URL through here.
 * Cronet's class names are not obfuscated.
 */
internal val BytecodePatchContext.cronetUrlRequestConstructorMethod by gettingFirstMethodDeclaratively {
    definingClass(CRONET_URL_REQUEST_CLASS)
    accessFlags(AccessFlags.PUBLIC, AccessFlags.CONSTRUCTOR)
}
