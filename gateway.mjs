export const API = 'https://api.sms-gate.app/3rdparty/v1';

export function normalizePhone(value) {
  let phone = value.trim().replace(/[\s()-]/g, '');
  if (/^[67]\d{7}$/.test(phone)) phone = '+591' + phone;
  if (!/^\+[1-9]\d{7,14}$/.test(phone)) throw new Error('Escribe un celular boliviano de 8 dígitos o un número internacional con + y código de país.');
  return phone;
}

export function payloadFor(phone, text, deviceId, sim, id) {
  if (!text.trim()) throw new Error('Escribe el mensaje de prueba.');
  if (!deviceId) throw new Error('Selecciona el teléfono que enviará el SMS.');
  if (sim && !['1', '2'].includes(sim)) throw new Error('Selecciona una SIM válida.');
  return {id, textMessage: {text: text.trim()}, phoneNumbers: [normalizePhone(phone)], deviceId,
    ...(sim ? {simNumber: Number(sim)} : {}), withDeliveryReport: true, ttl: 300};
}

export function basicAuth(username, password) {
  if (!username || !password || username.includes(':')) throw new Error('Revisa el usuario y contraseña de SMSGate.');
  return 'Basic ' + btoa(Array.from(new TextEncoder().encode(username + ':' + password), b => String.fromCharCode(b)).join(''));
}

export async function request(path, authorization, body, fetcher = fetch) {
  const sending = body !== undefined;
  let response;
  try {
    response = await fetcher(API + path, {
      method: sending ? 'POST' : 'GET', mode: 'cors', credentials: 'omit', cache: 'no-store', referrerPolicy: 'no-referrer',
      headers: {Authorization: authorization, ...(sending ? {'Content-Type': 'application/json'} : {})},
      ...(sending ? {body: JSON.stringify(body)} : {}), signal: AbortSignal.timeout(20000)
    });
  } catch {
    throw new Error(sending
      ? 'No se pudo confirmar la solicitud. Podría haberse enviado. Consulta su estado y verifica con el destinatario antes de repetir.'
      : 'No se pudo conectar. Revisa internet y Cloud Server. Si persiste, puede haber un bloqueo CORS del navegador; no se puede resolver desactivando la seguridad del teléfono.');
  }
  if (!response.ok) {
    if ([401,403].includes(response.status)) throw new Error('Acceso rechazado. Revisa las credenciales y permisos de SMSGate.');
    if (response.status === 404) throw new Error('No se encontró el registro. Espera y consulta otra vez; no confirma que el SMS no haya salido.');
    throw new Error('La pasarela respondió con error HTTP ' + response.status + '. Verifica el estado en la app antes de repetir el envío.');
  }
  try { return await response.json(); }
  catch { throw new Error('Respuesta sin datos válidos. Verifica en la app puente antes de repetir.'); }
}

export function stateLabel(state) {
  return ({Pending:'En cola. Todavía no confirma envío.', Processed:'Procesado por Android. Aún no hay confirmación de envío.',
    Sent:'Enviado a la red celular. Todavía no confirma recepción.', Delivered:'El dispositivo destinatario confirmó la entrega.',
    Failed:'La pasarela informa un fallo. Verifica con el destinatario antes de repetir.',
    Cancelled:'Solicitud cancelada.', Cancelling:'Cancelación en proceso.'})[state] || 'Estado aún no disponible. Consulta de nuevo en unos segundos.';
}
