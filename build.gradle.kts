plugins {
    `kotlin-dsl`
    `maven-publish`
}

group = "io.github.z00mggwp"
version = "0.2.0"

repositories {
    google()
    mavenCentral()
}

dependencies {
    compileOnly("com.android.tools.build:gradle-api:8.0.2")
    testImplementation("junit:junit:4.13.2")
}

kotlin { jvmToolchain(17) }
java { withSourcesJar() }

gradlePlugin {
    plugins.create("permblame") {
        id = "io.github.z00mggwp.permblame"
        implementationClass = "io.github.z00mggwp.permblame.PermblamePlugin"
        displayName = "permblame"
        description = "Shows which library brought each permission into an Android app"
    }
}
