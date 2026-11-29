pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // MSAL transitive dependency (display-mask)
        maven("https://pkgs.dev.azure.com/MicrosoftDeviceSDK/DuoSDK-Public/_packaging/Duo-SDK-Feed/maven/v1") {
            // Only this one artifact may come from this extra repository (supply-chain hardening).
            content { includeGroup("com.microsoft.device.display") }
        }
    }
}
rootProject.name = "BauPhoto"
include(":app")
