pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Linphone SDK (AGPLv3), nur dieses eine Paket
        maven("https://download.linphone.org/maven_repository") { content { includeGroup("org.linphone.no-video") } }
    }
}
rootProject.name = "voicedesk-app"
include(":app")
