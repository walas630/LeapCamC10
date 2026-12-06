# Traducciones · LeapCam C10

La interfaz v0.5 incluye recursos Android (`app/src/main/res/values-*/strings.xml`) para: español (predeterminado), inglés (`en`), catalán (`ca`), francés (`fr`), alemán (`de`), italiano (`it`), rumano (`ro`), portugués (`pt`) y chino simplificado (`zh-rCN`).

Desde la aplicación se puede elegir un idioma o usar el del sistema. El cambio recrea la actividad; el vídeo deberá reabrirse si estaba en curso.

Para colaborar con una traducción, edita solo el `strings.xml` de la carpeta correspondiente, conserva las mismas claves y respeta los marcadores de formato `%1$s`, `%1$d`, `%2$d` y `%%`. No alteres identificadores internos ni los archivos de firma. Las traducciones requieren revisión nativa de terminología y pruebas de espacio en los botones.

Las etiquetas del vídeo original (velocidad, fecha y VIN) forman parte del propio fotograma H.264 y no se traducen.
