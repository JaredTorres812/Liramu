# Llave de firma SOLO DE PRUEBA

`liramu-test.jks` es una llave **de prueba**, pública a propósito. **No es la llave oficial de Liramu.**

- Firma únicamente los APK de debug (los APK de prueba de los PR y el del botón "Probar APK").
  Así cada APK de prueba se instala encima del anterior sin desinstalar.
- Nunca firma el APK oficial: el build `release` usa solo la llave de `keystore.properties`
  (los secretos `LIRAMU_KEYSTORE_*`), y el workflow oficial no toca esta carpeta.
- Como cualquiera puede verla, no sirve para comprobar que un APK es auténtico.

Datos: alias `liramu-test`, contraseña del almacén y de la llave `liramu-test`.
