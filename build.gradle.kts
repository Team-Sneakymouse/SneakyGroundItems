import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

plugins {
    kotlin("jvm") version "2.4.10"
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
    `maven-publish`
}

group = "io.github.team-sneakymouse"

version =
    providers.exec {
        workingDir(rootDir)
        commandLine("git", "show", "-s", "--format=%ct:%h", "--abbrev=12", "HEAD")
    }.standardOutput.asText.map { commit ->
        val (timestamp, hash) = commit.trim().split(":", limit = 2)
        val date =
            DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC)
                .format(Instant.ofEpochSecond(timestamp.toLong()))
        "$date-$hash"
    }.get()

repositories {
    maven {
        name = "papermc"
        url = uri("https://repo.papermc.io/repository/maven-public/")
    }
    maven {
        name = "playpro-repo"
        url = uri("https://maven.playpro.com")
    }
    mavenCentral()
    maven("https://maven.sneakyrp.com/sneakymouse")
}

dependencies {
    implementation(kotlin("stdlib"))
    paperweight.paperDevBundle("26.2.build.117-stable")
    // plots and plot membership (optional at runtime; only integration/sneakyplots names it)
    compileOnly("io.github.team-sneakymouse:sneakyplots:2026.12.26-272a8ebcc2c4") {
        isTransitive = false
    }
    // 23.3 was vendored; PlayPro Maven publishes through 23.2 / 24.x (listeners used by audit logger present).
    compileOnly("net.coreprotect:coreprotect:23.2") {
        isTransitive = false
    }
    compileOnly("io.github.team-sneakymouse:sneakyutils:2026.12.25-dc3b226c2894") {
        isTransitive = false
    }
    compileOnly("io.github.team-sneakymouse:sneakyitems:2026.11.18-8682c12c983d") {
        isTransitive = false
    }
    // Buying a ground item and collecting its payment go through SneakyEconomy (a required plugin; its jar carries the contract)
    compileOnly("io.github.team-sneakymouse:sneakyeconomy-api:2026.12.24-1d2beb5edec3")
    compileOnly("io.github.team-sneakymouse:magicspells:2026.10.15-f0a44ae377a3") {
        isTransitive = false
    }
    // stock for a restock (optional at runtime)
    compileOnly("io.github.team-sneakymouse:sneakybagofholding:2026.12.26-ecc0dc13fea6") {
        isTransitive = false
    }
    // the Duel Disks' card bonuses (optional at runtime; only integration/CardMoves names it)
    compileOnly("io.github.team-sneakymouse:sneakyskills:2026.12.28-f825d3bdbf3d") {
        isTransitive = false
    }
    // optional at runtime: SneakyDiagnostics measures the plugin when installed (integration/Probe.java); never bundled
    compileOnly("io.github.team-sneakymouse:SneakyDiagnostics-API:2026.10.30-3b422b67e32e")

    testImplementation(kotlin("test"))
    testImplementation("org.mockito:mockito-core:5.23.0")
    testImplementation("io.papermc.paper:paper-api:26.2.build.117-stable")
}

configurations.testCompileOnly {
    extendsFrom(configurations.compileOnly.get())
}

kotlin {
    jvmToolchain(25)
}

java {
    withSourcesJar()
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

tasks {
    processResources {
        inputs.property("version", project.version.toString())
        filesMatching("paper-plugin.yml") {
            expand("version" to project.version.toString())
        }
    }

    jar {
        archiveBaseName.set(rootProject.name)
        archiveFileName.set("${rootProject.name}-${project.version}.jar")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        from(configurations.runtimeClasspath.get().map { dependency ->
            if (dependency.isDirectory) dependency else zipTree(dependency)
        })
    }

    test {
        useJUnitPlatform()
        workingDir = layout.buildDirectory.dir("test-runtime").get().asFile
        doFirst { workingDir.mkdirs() }
        // Packet adapter tests exercise the actual pinned Paper classes without bundling them.
        classpath += sourceSets.main.get().compileClasspath
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "sneakygrounditems"
            from(components["java"])
            pom {
                name.set("SneakyGroundItems")
                description.set("Dedicated Paper plugin for custom placed ground items.")
                url.set("https://github.com/Team-Sneakymouse/SneakyGroundItems")
                properties.put("sneakyrp.deployment.type", "paper-plugin")
                scm {
                    url.set("https://github.com/Team-Sneakymouse/SneakyGroundItems")
                    connection.set("scm:git:https://github.com/Team-Sneakymouse/SneakyGroundItems.git")
                }
            }
        }
    }
    repositories {
        maven {
            name = "sneakyrp"
            url = uri("https://maven.sneakyrp.com/sneakymouse")
            credentials(PasswordCredentials::class)
            authentication {
                create<org.gradle.authentication.http.BasicAuthentication>("basic")
            }
        }
    }
}

tasks.withType<PublishToMavenRepository>().configureEach {
    dependsOn(tasks.check)
}
