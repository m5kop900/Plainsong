pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "Plainsong"
include(":app", ":shared")
project(":shared").projectDir = file("../shared")
