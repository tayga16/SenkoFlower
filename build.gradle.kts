plugins {
    kotlin("jvm") version "2.1.0"
    id("org.jetbrains.compose") version "1.7.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0"
}

group = "app.zvuk"
version = "0.1.2"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("net.java.dev.jna:jna-platform:5.15.0")
    implementation("com.google.code.gson:gson:2.11.0")

    val javafxVersion = "21.0.5"
    implementation("org.openjfx:javafx-base:$javafxVersion:win")
    implementation("org.openjfx:javafx-graphics:$javafxVersion:win")
    implementation("org.openjfx:javafx-controls:$javafxVersion:win")
    implementation("org.openjfx:javafx-media:$javafxVersion:win")
    implementation("org.openjfx:javafx-swing:$javafxVersion:win")
    implementation("org.openjfx:javafx-web:$javafxVersion:win")
}

kotlin {
    jvmToolchain(21)
}

compose.desktop {
    application {
        mainClass = "app.zvuk.player.MainKt"
        jvmArgs += listOf(
            "-Xms32m",
            "-Xmx512m",
            "-XX:MaxMetaspaceSize=256m",
            "-XX:+UseSerialGC",
            "-XX:MinHeapFreeRatio=15",
            "-XX:MaxHeapFreeRatio=30",
            "-XX:TieredStopAtLevel=1",
            "-Dfile.encoding=UTF-8",
        )
        nativeDistributions {
            packageName = "Project Senko Flower"
            description = "Project: Senko Flower"
            packageVersion = project.version.toString()
            windows {
                iconFile.set(project.file("src/main/resources/senko-flower.ico"))
            }
            modules(
                "java.compiler", "java.instrument", "java.net.http", "java.scripting", "java.sql",
                "jdk.jfr", "jdk.jsobject", "jdk.unsupported", "jdk.unsupported.desktop", "jdk.xml.dom",
            )
        }
    }
}

tasks.register("printRuntimeClasspath") {
    val cp = configurations["runtimeClasspath"]
    doLast { println(cp.asPath) }
}
