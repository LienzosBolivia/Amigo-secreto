# Amigo secreto · App Android

Aplicación Android nativa y sin conexión a internet para realizar el sorteo de Amigo Secreto y enviar cada resultado por SMS directo desde tu SIM **sin guardar los mensajes enviados en el historial del teléfono**.

## Descargar el APK

- **Desde GitHub Pages:** https://lienzosbolivia.github.io/Amigo-secreto/
- **Directo en el repositorio:** [`downloads/amigo-secreto.apk`](downloads/amigo-secreto.apk) ([`SHA-256`](downloads/amigo-secreto.apk.sha256))

## Cómo funciona sin dejar historial

1. En Android 4.4+, solo la aplicación que tiene el **rol oficial de SMS (`ROLE_SMS`)** controla la escritura en el historial local (`content://sms`).
2. Al activar temporalmente el rol dentro de **Amigo Secreto**, la app envía los SMS mediante `SmsManager` **sin escribir copia en `Sent` / `Outbox`**, y además ejecuta una limpieza defensiva por si alguna capa del fabricante intentó registrar el envío.
3. Si recibes algún SMS mientras Amigo Secreto tiene el rol temporal, `SmsDeliverReceiver` lo guarda en tu bandeja de entrada normal (`Inbox`) y muestra una notificación para no perder mensajes entrantes.
4. Al terminar el sorteo, tocas **Restaurar app de SMS normal** para volver a Google Messages, Samsung Messages o tu app habitual.

## Instalación y uso rápido

1. Descarga [`downloads/amigo-secreto.apk`](downloads/amigo-secreto.apk) en tu Android (8.0 o superior) e instálalo.
2. Abre la app y toca **Activar rol SMS temporal**.
   - *Nota para Android 13–16 (sideload):* si el botón de rol o permisos aparece bloqueado por "Configuración restringida", toca **¿Configuración restringida? Abrir info de la app**, pulsa **⋮** (arriba a la derecha) → **Permitir configuración restringida**, confirma tu huella/PIN y vuelve a activar el rol.
3. Usa la pestaña **Prueba 1 SMS** para validar con 1 número de confianza que el SMS llega y no queda en tu app normal de Mensajes.
4. Pasa a **Sorteo**, agrega participantes (uno a uno o con **Pegar lista rápida** en formato `Nombre, Celular`), configura restricciones opcionales, edita la plantilla si quieres y pulsa **Sortear y enviar SMS**.
5. Al finalizar, toca **Limpiar sorteo de la memoria** y **Restaurar app de SMS normal**.

## Privacidad y límites transparentes

- **Cero permiso de internet:** `AndroidManifest.xml` no declara `android.permission.INTERNET`. Todo ocurre localmente en el teléfono.
- **Cero spoilers:** los emparejamientos se calculan en memoria con `SecureRandom` y nunca se muestran en pantalla, ni en notificaciones, ni en `Logcat`. Solo se muestra el estado de envío (`Pendiente`, `Enviando`, `Enviado`, `Entregado` o `Error` con botón individual de reintento).
- **Límites inevitables:** cada participante recibe y conserva el SMS en su propio teléfono, y el envío utiliza tu línea celular (saldo/plan de SMS y registro de la operadora).

## Compilar y probar desde cero

Requiere Java 17/21 y Android SDK (`aapt2`, `d8`, `zipalign`, `apksigner`):

```bash
bash android/build-apk.sh
```

El script ejecuta primero las pruebas unitarias Java (`android/tests/AmigoSecretoTests.java`), compila recursos y código Java 8 sin dependencias externas, empaqueta y firma [`downloads/amigo-secreto.apk`](downloads/amigo-secreto.apk), verifica la firma y valida que `android.permission.INTERNET` no exista en el manifest.

> **Nota de firma:** las compilaciones del repositorio y GitHub Actions usan `android/sideload-debug.keystore`, una clave pública de sideloading incluida en el repo para permitir actualizaciones directas del APK sin tener que desinstalar la app.
