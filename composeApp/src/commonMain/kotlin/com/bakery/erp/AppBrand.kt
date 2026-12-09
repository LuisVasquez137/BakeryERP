package com.bakery.erp

/**
 * Nombre comercial de la app: la ÚNICA fuente.
 *
 * Todo texto que la gente ve con el nombre sale de aquí (`AppBrand.NAME`). Además
 * `composeApp/build.gradle.kts` lee esta misma línea con una expresión regular para:
 *  - el nombre debajo del ícono en Android (`@string/app_name`, vía `resValue`), y
 *  - el `<title>` de la web y el título del aviso push web (`@APP_NAME@` en jsMain/resources).
 * Por eso la línea de `NAME` debe quedar con esta forma exacta: `const val NAME = "..."`.
 *
 * Lo que NO puede leer Kotlin lleva su propia copia, una sola vez cada una:
 *  - `functions/brand.js` (Cloud Functions),
 *  - `iosApp/iosApp/Info.plist` (`CFBundleDisplayName`),
 *  - textos estáticos: las páginas de `docs/` y `playstore/FICHA_PLAY_STORE.md`.
 *
 * Lo que NO se cambia con el nombre, a propósito (no se ve y romperlo cuesta datos):
 * el id de la app `com.bakery.erp`, el canal de avisos `bakeos_pedidos`, el archivo de
 * preferencias `bakeos_ui_prefs` y los valores guardados del puente ComandaYa
 * (`externalOrigin = "BAKEOS"`, `bakeosBranchMap`, cabecera `x-bakeos-key`).
 * Historia: BakeOS → Migando (dic 2026).
 */
object AppBrand {
    const val NAME = "Migando"
}
