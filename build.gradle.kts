plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("com.gradleup.shadow") version "9.6.1"
}

group = "net.asaken1021"
version = "1.0.0"

val velocityVersion = "4.3.1"
val libsPackage = "net.asaken1021.velocitywhitelist.libs"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") { name = "papermc" }
}

dependencies {
    // Velocity 本体が実行時に提供するもの（Adventure / Brigadier / Guice / SLF4J など）は同梱しない
    compileOnly("com.velocitypowered:velocity-api:$velocityVersion")

    // Velocity が提供しないライブラリは shadowJar で同梱し、他プラグインと衝突しないよう relocate する
    implementation(kotlin("stdlib"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation(kotlin("test"))
    testImplementation("com.velocitypowered:velocity-api:$velocityVersion")
}

kotlin {
    jvmToolchain(25)
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("velocity-plugin.json") { expand(props) }
}

tasks.shadowJar {
    archiveClassifier.set("")
    relocate("kotlin", "$libsPackage.kotlin")
    relocate("kotlinx", "$libsPackage.kotlinx")
    relocate("org.intellij.lang.annotations", "$libsPackage.annotations.intellij")
    relocate("org.jetbrains.annotations", "$libsPackage.annotations.jetbrains")
    exclude(
        "META-INF/*.kotlin_module",
        "META-INF/maven/**",
        "META-INF/proguard/**",
        "META-INF/com.android.tools/**",
        "META-INF/versions/*/module-info.class", "module-info.class")
    mergeServiceFiles()
}

tasks.jar {
    // 依存を含まない jar は誤って配置されないよう分類子を付ける
    archiveClassifier.set("plain")
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

tasks.test {
    useJUnitPlatform()
}
