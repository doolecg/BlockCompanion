// BlockCompanion for the Voxelyn loader. A build of its own, because Voxelyn's Gradle plugin comes from its dev kit. The
// code is the core library and the Minecraft 26.4.1 code of ../mc-26.4; only what differs per loader is in src.
import java.util.Properties

plugins {
    id("net.voxelyn.mod") version "0.1.0"
}

val mc = file("../mc-26.4/common/src/main")

// The same version as the other jars.
version = Properties().apply { file("../gradle.properties").inputStream().use(::load) }.getProperty("mod_version")
group = "io.blockcompanion"

base {
    archivesName = "blockcompanion-voxelyn-" + providers.gradleProperty("minecraft_version").get()
}

repositories {
    // The API and the loader, from the dev kit and nowhere else.
    exclusiveContent {
        forRepository { maven { url = uri(providers.gradleProperty("voxelynKit").getOrElse("..") + "/repo") } }
        filter { includeGroupAndSubgroups("net.voxelyn") }
    }
}

sourceSets.main {
    java {
        srcDir("../core/src/main/java")
        srcDir(mc.resolve("java"))
        // The mixins, and the one class that uses an accessor: src has events and an access widener instead.
        exclude { it.file.startsWith(mc) && (it.path.startsWith("io/blockcompanion/mixin") || it.name == "PlacementState.java") }
    }
    resources {
        srcDir(mc.resolve("resources"))
        exclude("*.mixins.json")
    }
}

tasks.jar {
    from("../LICENSE") { rename { "LICENSE_blockcompanion.txt" } }
}
