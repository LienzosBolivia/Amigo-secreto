# Amigo secreto · Prueba de envío SMS

Primera etapa: página móvil para conectar SMS Gateway para Android y enviar un mensaje de prueba a un solo número. Todavía no realiza el sorteo.

## Abrir la aplicación

Con GitHub Pages publicado desde `main`, carpeta `/`:

https://lienzosbolivia.github.io/Amigo-secreto/

1. Desde el botón de la página, abre las versiones oficiales de [SMS Gateway](https://github.com/capcom6/android-sms-gateway/releases/latest) e instala el APK estable en tu Android.
2. Concede el permiso para enviar SMS. Activa **Cloud Server** y mantén internet y cobertura celular.
3. Introduce en la página el usuario y contraseña que muestra la app. No publiques ni compartas estas credenciales.
4. Pulsa **Conectar teléfono**, elige el dispositivo y, si corresponde, la SIM.
5. Escribe el número (8 dígitos de Bolivia o formato internacional) y un texto de prueba. Pulsa **Enviar SMS de prueba**.
6. Consulta el estado. Una solicitud aceptada o en cola no confirma envío ni entrega. Confirma también con el destinatario.

Después de una solicitud no se repite el envío automáticamente, ni siquiera si la respuesta se pierde. Se conserva su ID solo en memoria para consultar el estado. Antes de preparar otra prueba, comprueba que no haya llegado la anterior. Recargar la página pierde ese ID; revisa la app y al destinatario antes de repetir.

## Límite importante: historial y secreto

**Esta etapa NO borra el SMS del historial del teléfono ni de SMSGate. No uses todavía resultados reales del sorteo.**

La [documentación de SMSGate](https://docs.sms-gate.app/faq/general/) confirma que los mensajes enviados aparecen en la aplicación predeterminada de SMS y que esta pasarela no implementa el rol de aplicación SMS predeterminada para ocultarlos.

Para el requisito de eliminar únicamente los SMS del sorteo tras enviarlos, habría que desarrollar y probar una app puente propia con el rol de SMS predeterminada y los permisos correspondientes de Android. La página web por sí sola no puede borrar el historial. Esa app no está implementada en esta etapa.

Aunque se elimine la copia del emisor, el destinatario conserva su mensaje; tampoco se puede garantizar un secreto absoluto frente al dueño de un dispositivo que procesa el sorteo. El objetivo práctico sería no mostrar resultados ni conservar copias accesibles en la interfaz o historial.

## Datos y conexión

- Sin analítica, dependencias externas, cookies, almacenamiento local ni service worker.
- Las credenciales y el ID del envío se mantienen solo en memoria de la pestaña. Limpiar o salir elimina los campos; no elimina registros de la pasarela, del teléfono ni de la operadora.
- El navegador envía credenciales, número y texto directamente al servicio HTTPS de SMSGate. Este prototipo utiliza su servicio de nube, no un servidor en GitHub.
- El código del repositorio es público; nunca agregues teléfonos, claves o mensajes reales a sus archivos.
- La integración depende de que SMSGate permita las solicitudes CORS desde el navegador. Si las bloquea, hace falta adaptar la arquitectura; desactivar la seguridad del navegador no es una solución.
- Un SMS usa la línea celular y las condiciones de la operadora. Un mensaje enviado por RCS en la app Mensajes no demuestra que la línea tenga SMS incluidos.

## Comprobaciones

`node --test tests/*.test.mjs`

Las pruebas automatizadas usan una pasarela simulada y no envían SMS reales. Verifican números, formato de solicitud, errores y ausencia de reintentos. La validación con SIM física requiere instalar el APK y probar desde un Android; no se ha realizado desde este entorno.

Para desarrollo local: `python3 -m http.server 8000` y abrir `http://localhost:8000`.
