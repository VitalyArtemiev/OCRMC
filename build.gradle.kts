// Top-level build file where you can add configuration options common to all sub-projects/modules.

buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("com.android.tools.build:gradle:9.5.3")
        // Pins the Kotlin version used by AGP's built-in Kotlin support.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")

        // NOTE: Do not place your application dependencies here; they belong
        // in the individual module build.gradle.kts files
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
        // DFMlib local development builds (gradlew publishToMavenLocal in the DFMlib checkout)
        mavenLocal()
        // DFMlib from GitHub Packages: needs gpr.user/gpr.key in ~/.gradle/gradle.properties
        // (token with read:packages) or GITHUB_ACTOR/GITHUB_TOKEN in the environment.
        maven {
            url = uri("https://maven.pkg.github.com/vitalyartemiev/dfmlib")
            credentials {
                username = (findProperty("gpr.user") as String?) ?: System.getenv("GITHUB_ACTOR")
                password = (findProperty("gpr.key") as String?) ?: System.getenv("GITHUB_TOKEN")
            }
            content { includeGroup("me.vital") }
        }
    }
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}
