// YTDead's ad blocking code, packaged as its own extension (ytdead.rve). A file name of its own
// keeps it from being shadowed by youtube.rve of ReVanced's official bundle when ReVanced
// Manager loads both bundles together.
dependencies {
    compileOnly(project(":extensions:shared:library"))
    compileOnly(libs.annotation)
}

android {
    defaultConfig {
        minSdk = 26
    }
}
