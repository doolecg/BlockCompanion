// A Voxelyn mod. The Gradle plugin, the API and the loader come from the dev kit's "repo" folder: by default the
// one next to this project (the kit unzips as template/ beside repo/). If you move this project, point at the kit with
// voxelynKit=C:/path/to/voxelyn-dev-kit in gradle.properties.
pluginManagement {
    val kit = providers.gradleProperty("voxelynKit").getOrElse("..")
    repositories {
        // Only the kit may supply Voxelyn's own plugin, whatever else is published under that name.
        exclusiveContent {
            forRepository { maven { url = uri("$kit/repo") } }
            filter { includeGroupAndSubgroups("net.voxelyn") }
        }
        gradlePluginPortal()
    }
}

rootProject.name = "blockcompanion"
