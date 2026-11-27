# YTDead patches for ReVanced

YTDead's ad blocking for the official YouTube app, as a patch bundle for
[ReVanced Manager](https://revanced.app). The bundle is ReVanced's own patches plus one more,
**YTDead ad blocking**.

## What it blocks, compared with YTDead

| YTDead (the app's helper extension) | In the patched YouTube app |
|---|---|
| Removes ad data (`adPlacements`, `playerAds`, `adSlots`) from YouTube's responses | ReVanced's **Video ads** patch stops the app loading video ads |
| Removes ad renderers from feeds, search, watch-next and Shorts; hides leftover ad boxes | ReVanced's **Hide ads** patch filters the same ad types |
| Blocks ad servers, ad-break and mid-roll lookups, ad tracking pings and stitched ad streams (`background.js`) | **YTDead ad blocking**: the same rules, applied to every request the app makes through Cronet ([`YTDeadAdBlockingPatch.java`](overlay/extensions/ytdead/src/main/java/app/revanced/extension/ytdead/YTDeadAdBlockingPatch.java)) |
| Mutes, skips and fast-forwards ads that still play | Not needed: with the patches above, the ads are never loaded |

A blocked request is pointed at `https://127.0.0.1/`, so it fails at once, like a request an
ad blocker cancelled. The patch adds **Block ad requests (YTDead)** to ReVanced's *Ads*
settings in YouTube (on by default).

## Use it

1. On your phone, download **YTDead-patches.rvp** from the
   [`patches-latest` release](../../../releases/tag/patches-latest).
2. In ReVanced Manager, add a patch bundle from storage and pick that file.
   This bundle already holds all of ReVanced's own patches, so you can turn off ReVanced's
   official bundle in Manager; patching with both on gives each patch twice.
3. Patch YouTube with that bundle. Keep **Video ads**, **Hide ads** and **YTDead ad blocking**
   selected. You also need **GmsCore support** (on by default) and
   [MicroG-RE](https://github.com/ReVanced/GmsCore) to sign in. Use a YouTube version the
   bundle supports (Manager shows them; the newest is 20.40.45).

## Build

`revanced/build.sh` fetches ReVanced's patches from their GitLab repository at a pinned commit,
adds [`overlay/`](overlay), and builds the `.rvp`. The workflow
`.github/workflows/revanced-patches.yml` runs it on every change here; a push to `main` (or
running the workflow by hand) publishes the bundle to the `patches-latest` release.

Building outside GitHub Actions needs a GitHub token with `read:packages`, because ReVanced's
build tools are on GitHub Packages:

```sh
export ORG_GRADLE_PROJECT_githubPackagesUsername=<github user>
export ORG_GRADLE_PROJECT_githubPackagesPassword=<token>
revanced/build.sh
```

To follow a newer ReVanced release, change `PATCHES_COMMIT` in `build.sh`, and the YouTube
versions in the patch's `compatibleWith` to match ReVanced's *Video ads* patch.

ReVanced's patches are under the GNU GPL version 3, like YTDead.
