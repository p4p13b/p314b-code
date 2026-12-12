# Pruebas de la app en la JVM

Prueban la parte de la app que no necesita pantalla (`Datos.kt`,
`Formato.kt`): la memoria local (`Almacen`), las versiones y el formato
del borrador que lee el buzón. Corren sin el SDK de Android: usan las
clases de Android que publica Robolectric en Maven Central
(`android-all`).

    cd app-movil/pruebas-jvm && gradle test

`stubs/Stubs.kt` es una copia de `Verso` y `Poema` (de `Verso.kt`, sin
Compose), lo único que `Datos.kt` necesita de ese archivo. Si cambia el
formato de los versos, hay que copiarlo de nuevo.
