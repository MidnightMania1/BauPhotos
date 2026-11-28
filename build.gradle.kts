plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// The project lives in OneDrive, whose sync locks files in build/. Build outside of it.
val outsideBuildRoot = System.getenv("LOCALAPPDATA")?.let { file("$it/BauPhotoBuild") }
if (outsideBuildRoot != null) {
    allprojects { layout.buildDirectory.set(File(outsideBuildRoot, project.name)) }
}
