import test from "node:test";
import assert from "node:assert/strict";

import {
  base64UrlDecode,
  base64UrlEncode,
  decodeAssignmentToken,
  encodeAssignmentToken,
  extractTokenFromInput
} from "../web/crypto-link.mjs";
import {
  buildParticipantLink,
  buildWhatsappUrl,
  generateAssignments,
  normalizeWhatsappPhone,
  parseBulkList,
  validateParticipants
} from "../web/draw.mjs";

function seededRandomIntFactory(seed) {
  let state = seed >>> 0;
  return (max) => {
    state = (1664525 * state + 1013904223) >>> 0;
    return state % max;
  };
}

test("crypto-link round-trip con tildes, ñ, emojis, evento y nota", () => {
  const token = encodeAssignmentToken({
    giver: "Sofía Ñuñez",
    receiver: "José Ángel 🎁",
    eventName: "Navidad Oficina 2026",
    note: "Presupuesto Bs. 50 · Viernes 20:00"
  });

  const decoded = decodeAssignmentToken(token);
  assert.deepEqual(decoded, {
    giver: "Sofía Ñuñez",
    receiver: "José Ángel 🎁",
    eventName: "Navidad Oficina 2026",
    note: "Presupuesto Bs. 50 · Viernes 20:00"
  });
});

test("crypto-link usa nonce aleatorio y oculta nombres en el token", () => {
  const payload = {
    giver: "Valentina",
    receiver: "Alejandro",
    eventName: "Familia",
    note: ""
  };
  const t1 = encodeAssignmentToken(payload);
  const t2 = encodeAssignmentToken(payload);

  assert.notEqual(t1, t2);
  assert.equal(t1.includes("Valentina"), false);
  assert.equal(t1.includes("Alejandro"), false);

  const rawText = new TextDecoder("utf-8", { fatal: false }).decode(base64UrlDecode(t1));
  assert.equal(rawText.includes("Valentina"), false);
  assert.equal(rawText.includes("Alejandro"), false);
});

test("crypto-link rechaza tokens manipulados, truncados o vacíos", () => {
  const token = encodeAssignmentToken({ giver: "Ana", receiver: "Beto" });
  const mid = Math.floor(token.length / 2);
  const flippedChar = token[mid] === "A" ? "B" : "A";
  const tampered = `${token.slice(0, mid)}${flippedChar}${token.slice(mid + 1)}`;

  assert.throws(() => decodeAssignmentToken(tampered), /inválido/i);
  assert.throws(() => decodeAssignmentToken(token.slice(0, -4)), /inválido/i);
  assert.throws(() => decodeAssignmentToken(""), /inválido/i);
  assert.throws(() => decodeAssignmentToken("no-es-un-token"), /inválido/i);
});

test("extractTokenFromInput extrae token desde URL completa, hash, mensaje o código suelto", () => {
  const tok = encodeAssignmentToken({ giver: "Ana", receiver: "Carla" });
  assert.equal(
    extractTokenFromInput(`https://lienzosbolivia.github.io/Amigo-secreto/?r=${tok}`),
    tok
  );
  assert.equal(
    extractTokenFromInput(`https://lienzosbolivia.github.io/Amigo-secreto/#r=${tok}`),
    tok
  );
  assert.equal(
    extractTokenFromInput(`Hola Ana! Abre tu enlace: https://lienzosbolivia.github.io/Amigo-secreto/?r=${tok}`),
    tok
  );
  assert.equal(extractTokenFromInput(`  ${tok}  `), tok);
  assert.equal(extractTokenFromInput("   "), "");
});

test("base64UrlEncode y base64UrlDecode mantienen fidelidad binaria", () => {
  for (const len of [0, 1, 2, 3, 4, 15, 32, 65]) {
    const bytes = new Uint8Array(len);
    for (let i = 0; i < len; i += 1) bytes[i] = (i * 37 + 11) & 0xff;
    if (len === 0) {
      assert.equal(base64UrlEncode(bytes), "");
    } else {
      const enc = base64UrlEncode(bytes);
      assert.equal(enc.includes("="), false);
      assert.deepEqual(base64UrlDecode(enc), bytes);
    }
  }
});

test("normalizeWhatsappPhone soporta vacío, Bolivia 6/7 e internacional", () => {
  assert.equal(normalizeWhatsappPhone(""), "");
  assert.equal(normalizeWhatsappPhone("   "), "");
  assert.equal(normalizeWhatsappPhone("7000 0001"), "59170000001");
  assert.equal(normalizeWhatsappPhone("+591 6123-4567"), "59161234567");
  assert.equal(normalizeWhatsappPhone("59171234567"), "59171234567");
  assert.equal(normalizeWhatsappPhone("+54 9 11 1234-5678"), "5491112345678");

  for (const bad of ["123", "50000000", "+59150000000", "70000001,70000002", "abc"]) {
    assert.throws(() => normalizeWhatsappPhone(bad), /inválido/i);
  }
});

test("parseBulkList soporta nombres con y sin teléfono con distintos separadores", () => {
  const parsed = parseBulkList([
    "",
    "Ana, 70000001",
    "Beto; +5916000-0002",
    "Carla: 7000 0003",
    "Diego - +54 9 11 2222-3333",
    "Elena",
    ""
  ].join("\n"));

  assert.equal(parsed.length, 5);
  assert.equal(parsed[0].nombre, "Ana");
  assert.equal(parsed[0].telefono, "59170000001");
  assert.equal(parsed[1].telefono, "59160000002");
  assert.equal(parsed[2].telefono, "59170000003");
  assert.equal(parsed[3].telefono, "5491122223333");
  assert.equal(parsed[4].nombre, "Elena");
  assert.equal(parsed[4].telefono, "");
});

test("validateParticipants exige mínimo 3, nombres únicos y celulares únicos si están presentes", () => {
  assert.throws(
    () => validateParticipants([
      { id: "1", nombre: "Ana", telefono: "" },
      { id: "2", nombre: "Beto", telefono: "" }
    ]),
    /al menos 3/i
  );

  assert.throws(
    () => validateParticipants([
      { id: "1", nombre: "Ana", telefono: "" },
      { id: "2", nombre: "ana", telefono: "" },
      { id: "3", nombre: "Carla", telefono: "" }
    ]),
    /duplicado/i
  );

  assert.throws(
    () => validateParticipants([
      { id: "1", nombre: "Ana", telefono: "70000001" },
      { id: "2", nombre: "Beto", telefono: "+59170000001" },
      { id: "3", nombre: "Carla", telefono: "" }
    ]),
    /repetido|más de un/i
  );

  // Múltiples teléfonos vacíos sí son válidos
  validateParticipants([
    { id: "1", nombre: "Ana", telefono: "" },
    { id: "2", nombre: "Beto", telefono: "" },
    { id: "3", nombre: "Carla", telefono: "" }
  ]);
});

test("generateAssignments produce sorteos válidos en 200 ejecuciones con exclusiones", () => {
  const list = [
    { id: "A", nombre: "Ana", telefono: "" },
    { id: "B", nombre: "Beto", telefono: "" },
    { id: "C", nombre: "Carla", telefono: "" },
    { id: "D", nombre: "Diego", telefono: "" },
    { id: "E", nombre: "Elena", telefono: "" },
    { id: "F", nombre: "Fabio", telefono: "" }
  ];
  const exclusions = [
    { giverId: "A", receiverId: "B" },
    { giverId: "B", receiverId: "A" },
    { giverId: "C", receiverId: "D" },
    { giverId: "D", receiverId: "C" }
  ];
  const forbidden = new Set(["A->B", "B->A", "C->D", "D->C"]);

  for (let seed = 1; seed <= 200; seed += 1) {
    const assignments = generateAssignments(list, exclusions, seededRandomIntFactory(seed));
    assert.equal(assignments.length, 6);

    const givers = new Set();
    const receivers = new Set();
    for (const { giver, receiver } of assignments) {
      assert.notEqual(giver.id, receiver.id);
      assert.equal(forbidden.has(`${giver.id}->${receiver.id}`), false);
      givers.add(giver.id);
      receivers.add(receiver.id);
    }
    assert.equal(givers.size, 6);
    assert.equal(receivers.size, 6);
  }
});

test("generateAssignments lanza error claro cuando las exclusiones hacen imposible el sorteo", () => {
  const three = [
    { id: "A", nombre: "Ana", telefono: "" },
    { id: "B", nombre: "Beto", telefono: "" },
    { id: "C", nombre: "Carla", telefono: "" }
  ];
  assert.throws(
    () => generateAssignments(three, [
      { giverId: "A", receiverId: "B" },
      { giverId: "A", receiverId: "C" }
    ]),
    /restricción/i
  );
  assert.throws(
    () => generateAssignments(three, [
      { giverId: "A", receiverId: "B" },
      { giverId: "B", receiverId: "C" },
      { giverId: "C", receiverId: "B" }
    ]),
    /posible/i
  );
});

test("buildParticipantLink y buildWhatsappUrl generan URLs limpias y sin spoilers", () => {
  const token = encodeAssignmentToken({ giver: "Ana", receiver: "SecretaPersona" });
  const link = buildParticipantLink("https://lienzosbolivia.github.io/Amigo-secreto/#organizador", token);
  assert.equal(link, `https://lienzosbolivia.github.io/Amigo-secreto/?r=${token}`);

  const waWithPhone = buildWhatsappUrl("59170000001", "Ana", "Navidad", link);
  assert.match(waWithPhone, /^https:\/\/wa\.me\/59170000001\?text=/);
  assert.equal(decodeURIComponent(waWithPhone).includes("SecretaPersona"), false);

  const waNoPhone = buildWhatsappUrl("", "Ana", "", link);
  assert.match(waNoPhone, /^https:\/\/wa\.me\/\?text=/);
  assert.equal(decodeURIComponent(waNoPhone).includes("SecretaPersona"), false);
});
