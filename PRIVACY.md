# Privacidad

- LeapCam C10 trabaja de forma local; no necesita conexión a Internet ni solicita permisos de red.
- El usuario elige explícitamente los archivos o carpetas a los que concede acceso.
- La URI de la última carpeta se almacena en las preferencias privadas de la aplicación para facilitar próximos accesos. Puedes revocar el permiso desde los ajustes del dispositivo, borrar datos o seleccionar otra carpeta.
- Las grabaciones originales no se envían a ningún servidor. Las copias temporales necesarias para la reproducción se almacenan en la caché privada de Android.
- Las capturas solo se guardan cuando lo solicita el usuario y el MP4 exportado se guarda en el destino que el usuario elige.
- No se incluyen SDK de analítica ni anuncios.

Estas afirmaciones describen el código fuente de la versión 0.4.0. Comprueba la procedencia e integridad de cualquier APK recibido de terceros.

## Grabación de pantalla (v0.5 experimental)

- El botón REC abre el permiso nativo de grabación de pantalla de Android. La autorización se solicita para cada grabación.
- Mientras esté activo puede registrar cualquier contenido visible, incluidos controles, notificaciones del sistema y datos incrustados en el vídeo del coche. **Revisa las grabaciones antes de compartirlas públicamente.**
- No se solicita acceso al micrófono ni se registra audio. El MP4 se guarda en la biblioteca local de vídeos del teléfono (`Movies/LeapCamC10`) y se indica con una notificación mientras dura la grabación.
- El servicio deja de grabar cuando se sale de la vista horizontal o se abandona la aplicación; Android también permite revocar la captura.
- No existe transmisión a servidores: la app no declara permiso INTERNET.
