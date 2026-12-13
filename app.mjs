import {basicAuth, payloadFor, request, stateLabel} from './gateway.mjs';
const $ = id => document.getElementById(id);
let auth = '', lastId = '', locked = false, busy = false;
const status = text => { $('status').textContent = text; };
function controls() {
  $('connect').disabled = busy || locked;
  $('send').disabled = busy || locked || !auth || !$('device').value;
  $('check').disabled = busy || !auth || !lastId;
  $('new').hidden = !locked;
  $('new').disabled = busy;
  $('clear').disabled = busy;
  for (const id of ['username','password','device','sim','phone','message']) $(id).disabled = busy || locked || (id === 'device' && !auth);
}
$('connection').addEventListener('submit', async event => {
  event.preventDefault();
  if (busy || locked) return;
  busy = true; auth = ''; controls(); status('Buscando tu teléfono…');
  try {
    const nextAuth = basicAuth($('username').value.trim(), $('password').value);
    const result = await request('/devices', nextAuth);
    const devices = Array.isArray(result) ? result : result.devices;
    if (!Array.isArray(devices) || !devices.length) throw new Error('No hay teléfonos registrados. Activa Cloud Server en la app puente.');
    $('device').replaceChildren(new Option('Selecciona tu teléfono', ''));
    for (const device of devices) if (typeof device.id === 'string') $('device').add(new Option(device.name || device.id, device.id));
    if ($('device').options.length === 1) throw new Error('La pasarela no devolvió teléfonos válidos.');
    if ($('device').options.length === 2) $('device').selectedIndex = 1;
    auth = nextAuth; status('Conexión correcta. Ya puedes preparar el SMS de prueba.');
  } catch (error) { status(error.message); }
  finally { busy = false; controls(); }
});
$('device').addEventListener('change', controls);
$('message-form').addEventListener('submit', async event => {
  event.preventDefault();
  if (busy || locked || !auth) return;
  let payload;
  try { payload = payloadFor($('phone').value, $('message').value, $('device').value, $('sim').value, crypto.randomUUID()); }
  catch (error) { status(error.message); return; }
  // Keep the same ID for status lookup, including after a lost HTTP response.
  lastId = payload.id; locked = true; busy = true; controls(); status('Solicitando envío al teléfono…');
  try {
    const result = await request('/messages', auth, payload);
    if (typeof result.id === 'string') lastId = result.id;
    $('message').value = ''; $('phone').value = '';
    status('Solicitud aceptada. ' + stateLabel(result.state) + '\nConsulta el estado y confirma con el destinatario. El SMS permanece en el historial del teléfono.');
  } catch (error) { status(error.message); }
  finally { payload = null; busy = false; controls(); }
});
$('check').addEventListener('click', async () => {
  if (busy || !auth || !lastId) return;
  busy = true; controls(); status('Consultando estado…');
  try { status(stateLabel((await request('/messages/' + encodeURIComponent(lastId), auth)).state)); }
  catch (error) { status(error.message); }
  finally { busy = false; controls(); }
});
$('new').addEventListener('click', () => {
  if (busy || !confirm('Una nueva prueba puede enviar otro SMS. ¿Ya comprobaste el estado anterior y la recepción con el destinatario?')) return;
  locked = false; lastId = ''; $('message').value = ''; $('phone').value = ''; controls(); status('Nueva prueba. Escribe el número y mensaje.');
});
function clear() {
  auth = ''; lastId = ''; locked = false;
  $('connection').reset(); $('message-form').reset(); $('password').value = ''; $('username').value = ''; $('message').value = ''; $('phone').value = '';
  $('device').replaceChildren(new Option('Conecta primero tu app puente', ''));
  controls(); status('Campos limpiados y conexión cerrada. Esto no borra SMS ni registros de SMSGate.');
}
$('clear').addEventListener('click', clear);
window.addEventListener('pagehide', clear);
controls();
