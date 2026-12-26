// The Windows app: a build of its own, so nothing here can change the Android app. Run it from the root: ./gradlew -p desktop run
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "ghost-cable-tv-desktop"
