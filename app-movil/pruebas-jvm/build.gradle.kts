// Prueba en la JVM de la lógica de la app que no necesita pantalla (Datos.kt,
// Formato.kt) contra las clases de Android de Robolectric (android-all).
plugins { kotlin("jvm") version "2.0.20" }
repositories { mavenCentral() }
val app = file("../app/src/main/java/space/p314b/tallercito")
sourceSets.main { kotlin.setSrcDirs(listOf(app, file("stubs"))); kotlin.include("Datos.kt", "Formato.kt", "Stubs.kt") }
dependencies {
    val android = "org.robolectric:android-all:14-robolectric-10818077"
    compileOnly(android); testImplementation(android)
    testImplementation(kotlin("test")); testImplementation("junit:junit:4.13.2")
}

tasks.test { useJUnit(); testLogging { events("passed", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } }
