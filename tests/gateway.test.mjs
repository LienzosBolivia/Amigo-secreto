import {test} from 'node:test';
import assert from 'node:assert/strict';
import {normalizePhone,payloadFor,request,stateLabel,API} from '../gateway.mjs';
test('números bolivianos e internacionales y rechazo de entradas inválidas', () => {
  assert.equal(normalizePhone('7000 0000'), '+59170000000');
  assert.equal(normalizePhone('+54 (911) 1234-5678'), '+5491112345678');
  for (const input of ['123','hola','70000000,71111111','javascript:1']) assert.throws(() => normalizePhone(input));
});
test('un único destinatario, teléfono seleccionado y entrega solicitada', () => {
  assert.deepEqual(payloadFor('70000000',' Hola ','android','2','test-id'), {
    id:'test-id',textMessage:{text:'Hola'},phoneNumbers:['+59170000000'],deviceId:'android',simNumber:2,withDeliveryReport:true,ttl:300
  });
  assert.throws(() => payloadFor('70000000',' ','android','','id'));
  assert.throws(() => payloadFor('70000000','Hola','','','id'));
});
test('POST usa solo la pasarela HTTPS y no reintenta un envío incierto', async () => {
  let calls = 0;
  await assert.rejects(request('/messages','Basic test',{id:'id'}, async (url, options) => {
    calls++; assert.equal(url, API+'/messages'); assert.equal(options.method,'POST');
    assert.equal(options.credentials,'omit'); assert.equal(options.cache,'no-store');
    throw new TypeError('network');
  }), /Podría haberse enviado/);
  assert.equal(calls,1);
});
test('errores no revelan cuerpo de respuesta ni confunden cola con entrega', async () => {
  await assert.rejects(request('/devices','test',undefined, async () => ({ok:false,status:401})), /Acceso rechazado/);
  assert.match(stateLabel('Pending'),/no confirma envío/);
  assert.match(stateLabel('Sent'),/no confirma recepción/);
  assert.match(stateLabel('Delivered'),/confirmó la entrega/);
});
