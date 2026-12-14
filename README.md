# Amigo secreto · Web sin spoilers y App Android

Plataforma estática de Amigo Secreto alojada en GitHub Pages (`https://lienzosbolivia.github.io/Amigo-secreto/`) con dos formas de realizar el sorteo sin spoilers:

1. **En la web con enlaces cifrados por WhatsApp (recomendado y gratis):** no requiere instalar apps ni gastar saldo SMS.
2. **App Android nativa sin historial (`downloads/amigo-secreto.apk`):** alternativa 100% offline para enviar los resultados por SMS directo sin dejar rastro en Mensajes.

---

## Opción 1 · Sorteo en la página web (sin spoilers)

### Para participantes
- Abre el enlace secreto que te envió el organizador (`?r=...`).
- La página muestra **únicamente** una tarjeta cerrada con tu saludo y el botón **Descubrir mi Amigo Secreto** para revelar a quién le regalas.

### Para el organizador (apartado oculto y lista editable en el repo)
- **Cómo editar la lista en GitHub:** edita [`participantes.json`](participantes.json) directamente en el repositorio (el campo `telefono` es opcional).
- **Cómo abrir el panel oculto en la página:**
  - Toca **5 veces seguidas** el texto discreto del pie de página (`LienzosBolivia · Amigo Secreto`), **o**
  - Entra directamente a `https://lienzosbolivia.github.io/Amigo-secreto/#organizador`.
- Desde ahí puedes:
  1. Cargar o editar participantes y agregar restricciones opcionales (por ejemplo, parejas).
  2. Tocar **Generar sorteo secreto**: cada persona recibe un enlace individual cifrado (`?r=...`) sin mostrar jamás en pantalla quién le tocó a quién.
  3. Enviar cada enlace por **WhatsApp** con un toque (o copiarlo).
  4. Copiar el JSON actualizado (`Copiar JSON para el repo`) si quieres guardarlo permanentemente en [`participantes.json`](participantes.json).

---

## Opción 2 · App Android nativa por SMS (sin historial)

Aplicación Android (8.0 o superior) **sin permiso de internet** que adquiere temporalmente el rol oficial de SMS (`ROLE_SMS`) para enviar el sorteo directo desde tu SIM **sin guardar los mensajes enviados en el historial del teléfono**.

- **Desde GitHub Pages:** https://lienzosbolivia.github.io/Amigo-secreto/
- **Directo en el repositorio:** [`downloads/amigo-secreto.apk`](downloads/amigo-secreto.apk) ([`SHA-256`](downloads/amigo-secreto.apk.sha256))

### Uso rápido de la app Android
1. Descarga [`downloads/amigo-secreto.apk`](downloads/amigo-secreto.apk) e instálalo.
2. Abre la app y toca **Activar rol SMS temporal** (en Android 13–16 si aparece "Configuración restringida", abre info de la app → **⋮** → **Permitir configuración restringida**).
3. Haz primero 1 prueba en **Prueba 1 SMS** para verificar la confirmación verde de tu operadora.
4. Pasa a **Sorteo**, agrega participantes, configura restricciones opcionales y pulsa **Sortear y enviar SMS**.
5. Al terminar, limpia el sorteo de la memoria y toca **Restaurar app de SMS normal**.

---

## Compilar y probar desde cero

```bash
# Probar lógica web y cifrado de enlaces
node --test tests/web.test.mjs

# Probar, compilar y firmar el APK Android
bash android/build-apk.sh
```
