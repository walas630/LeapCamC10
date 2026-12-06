# LeapCam C10

**Visor Android de grabaciones H.264 del sistema de cuatro cámaras del Leapmotor C10.**

> Proyecto comunitario independiente y experimental. No está afiliado a Leapmotor, Stellantis ni al fabricante del vehículo. Probado por un usuario en HONOR 200 Pro con grabaciones del Leapmotor C10; otros modelos y firmware no están garantizados.

## Novedades experimentales de v0.5.0

- **Interfaz en nueve idiomas**: español, inglés, catalán, francés, alemán, italiano, rumano, portugués y chino simplificado. Selector «Idioma» con opción automática según el sistema. Los avisos y controles se traducen con recursos Android.
- **Pantalla completa:** botón **📷 JPG** para capturar la cámara/vista mostrada, **● REC / ■ STOP** para grabar la pantalla con permiso explícito de Android, y **◀ / ▶** para pasar entre grabaciones.
- **Preferencias persistentes:** recuerda cámara seleccionada, vista plana, intensidad de corrección, zoom y modo de encuadre.
- **Nombres JPG más descriptivos**, con cámara y hora de captura.

**IMPORTANTE — grabación REC:** utiliza la API del sistema *MediaProjection* para grabar **lo que se ve en la pantalla** (sin audio) en `Películas/LeapCamC10`, incluidas las barras/controles si permanecen visibles. Permite conservar una grabación de la cámara ampliada y su corrección óptica visual. No equivale a exportar directamente el flujo H.264 de esa cámara, y puede tener una resolución/framerate diferente del vídeo original. Cada inicio requiere permiso Android; la grabación se detiene al abandonar la vista completa o la aplicación. Esta función está pendiente de pruebas en dispositivos distintos al Honor 200 Pro.

## Funciones

- Reproducción **sin Internet** de H.264 Annex-B (`.h264`, `.264`, `.avc`) y MP4, con selección de FPS para H.264.
- Vista de las cuatro cámaras o individual: **delante, detrás, derecha e izquierda**.
- Pantalla completa horizontal, con modo **Ajustar / Rellenar** y controles que pueden ocultarse.
- Corrección aproximada del efecto ojo de pez mediante OpenGL ES 2.0, regulable y con zoom.
- Pausa, avance en la línea de tiempo, velocidad de reproducción y captura de imágenes JPG.
- Exportación a MP4 **sin recodificar** el H.264 original (no aplica la corrección óptica al vídeo exportado).
- Selección de una carpeta desde el almacenamiento interno o USB mediante el selector del sistema; la carpeta autorizada se **recuerda** para próximas sesiones.
- Grabaciones listadas de más reciente a más antigua; controles **Anterior**, **Siguiente** y **Actualizar lista**.

Los vídeos se procesan en el dispositivo. La aplicación no declara permiso de acceso a Internet ni incluye analítica ni publicidad. La grabación de pantalla usa un servicio visible con notificación y permiso explícito.

## Requisitos

- Android **10 (API 29)** o superior.
- Android Studio con SDK Android 35, JDK/Gradle JVM **21**.
- Gradle 8.11.1; Android Gradle Plugin 8.9.2.
- Una grabación compatible del Leapmotor C10 (por ejemplo, vídeo mosaico H.264 1280 × 960 a 25 FPS).

## Abrir el proyecto

1. Descarga el repositorio como ZIP desde **Code → Download ZIP** o clónalo con Git.
2. En **Android Studio → File → Open**, abre la carpeta donde están `settings.gradle` y `build.gradle`.
3. Configura **Gradle JVM: Java 21**. Sincroniza el proyecto.
4. Conecta un teléfono Android con **depuración USB** y pulsa **Run ▶**.
5. También puedes generar un APK de prueba desde **Build → Build Bundle(s)/APK(s) → Build APK(s)**. Se encontrará en `app/build/outputs/apk/debug/app-debug.apk`.

**Nota sobre el wrapper:** este proyecto conserva la configuración `gradle/wrapper/gradle-wrapper.properties` del proyecto original, pero el ZIP original no incluía `gradlew` ni `gradle-wrapper.jar`. Android Studio puede configurar Gradle al abrirlo; para compilar en CI o con `./gradlew` debes generar/incorporar el wrapper oficial de Gradle 8.11.1 en una instalación de confianza.

## Cómo utilizar

1. Si lo deseas, selecciona el **Idioma** al principio (el cambio reinicia el visor). Pulsa **Elegir carpeta** y concede acceso a la carpeta que contiene grabaciones. El permiso de lectura se conserva hasta que lo revoques desde Android o la carpeta deje de existir.
2. Pulsa un archivo del listado o usa **Anterior / Siguiente**.
3. Pulsa una de las cinco vistas. **Vista plana** solo se aplica al mostrar una cámara individual.
4. En **Horizontal**, selecciona **Ajustar** (mantiene todo el encuadre) o **Rellenar** (recorta para aprovechar la pantalla).
5. **Captura JPG** guarda la vista actual; **Guardar MP4** exporta la grabación original como MP4.
6. Desde la vista **Horizontal**, pulsa **📷 JPG** para fotografiar la vista ampliada. Usa **● REC** para pedir autorización a Android y comenzar a registrar lo mostrado; toca **■ STOP** para guardar. El sistema también mostrará un aviso permanente mientras se graba. No se captura audio.
7. Los botones **◀ / ▶** de la pantalla ampliada cambian de vídeo cuando no hay una grabación en marcha.

Orden conocido de los cuadrantes del C10: arriba izquierda = delantera; arriba derecha = trasera; abajo izquierda = derecha; abajo derecha = izquierda. El orden puede cambiar según firmware y configuración.

## Pruebas recomendadas antes de publicar un APK

- Compilar con **JDK 21** y SDK Android 35; firmar la APK `release` con **el mismo keystore** que v0.4.0, para permitir actualización sin desinstalar.
- Probar cambio de idioma: español, inglés, chino, rumano y sistema. Comprobar textos largos en horizontal y vertical.
- Abrir un `.h264` real; reproducir cuatro cámaras, elegir una, poner vista plana y guardar JPG desde horizontal.
- Pulsar REC, aceptar la captura de Android y confirmar que el vídeo se guarda y reproduce en `Películas/LeapCamC10`. Probar tanto STOP como salir de pantalla completa y denegar el permiso.
- Comprobar que no se graba cuando la app está en segundo plano, que no se recortan indebidamente los menús y que las notificaciones no revelan información privada.
- No subir grabaciones originales con matrículas, personas, ubicación o VIN. No publicar el APK sin completar esta verificación.

## Limitaciones conocidas

- La vista plana **no equivale a una calibración óptica exacta**: recorta bordes y puede alterar las letras superpuestas y las rectas de los extremos. Hay que calibrar cada lente para afinarla.
- El remultiplexado H.264→MP4 está orientado a grabaciones Annex-B del C10. Se presupone mosaico 1280 × 960 y 25 FPS por defecto. Algunos vídeos con otra codificación, SPS/PPS o tamaño pueden fallar.
- Se utiliza almacenamiento temporal al preparar los vídeos: necesitarás espacio libre suficiente. El tamaño máximo admitido por el procesador H.264 actual es inferior a 2 GB por archivo.
- El vídeo exportado conserva las **cuatro vistas originales** y no la cámara rectificada; una captura JPG sí puede mostrar la vista plana.
- Falta validar compilación y funcionamiento de v0.5.0 en un dispositivo real y especialmente la grabación de pantalla en Android 10–16. La v0.4.0 es la referencia funcional anterior. Es una versión de prueba, no una versión de Play Store.

## Privacidad y publicación de incidencias

**No subas grabaciones reales con matrículas, personas, ubicaciones o VIN visible a issues públicos.** Si compartes capturas, oculta la información identificativa y consulta previamente con las personas afectadas. Tampoco publiques archivos `.keystore`, contraseñas, APKs debug ni `local.properties`.

Para informar de un error, indica la versión de Android, modelo de móvil, firmware del vehículo, extensión del archivo y pasos para reproducirlo, sin subir vídeos privados.

## Desarrollo y licencia

Código Java, Android SDK y OpenGL ES 2.0, sin bibliotecas de terceros en el proyecto. La licencia del código se declara en [LICENSE](LICENSE) (MIT). Las marcas Leapmotor y C10 pertenecen a sus respectivos titulares.

Cambios: [CHANGELOG.md](CHANGELOG.md). Contribuciones: [CONTRIBUTING.md](CONTRIBUTING.md).

---

**English:** LeapCam C10 is an experimental, independent Android app to view local Leapmotor C10 dashcam recordings (Annex-B H.264 2×2 mosaic, 25 FPS by default). It supports per-camera views, approximate fisheye correction, landscape mode, screenshots and MP4 remuxing, fully offline. Android 10+; Android Studio/JDK 21. No affiliation with the car manufacturer. See Spanish instructions above and report bugs without publishing personal video footage.
