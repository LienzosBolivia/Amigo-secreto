function makeId() {
  if (typeof globalThis.crypto?.randomUUID === "function") {
    return globalThis.crypto.randomUUID();
  }
  const bytes = new Uint8Array(8);
  globalThis.crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

export function defaultRandomInt(max) {
  if (!Number.isInteger(max) || max <= 0) {
    throw new Error("Límite aleatorio inválido.");
  }
  const limit = 0x100000000 - (0x100000000 % max);
  const buf = new Uint32Array(1);
  while (true) {
    globalThis.crypto.getRandomValues(buf);
    if (buf[0] < limit) {
      return buf[0] % max;
    }
  }
}

export function normalizeWhatsappPhone(raw) {
  if (raw == null) {
    return "";
  }
  const str = String(raw).trim();
  if (!str) {
    return "";
  }
  if (/[,;\n\r]/.test(str)) {
    throw new Error(`Número de WhatsApp inválido: usa un solo número (${str}).`);
  }
  const compact = str.replace(/[\s().-]+/g, "");
  if (!/^\+?\d+$/.test(compact)) {
    throw new Error(`Número de WhatsApp inválido: "${str}".`);
  }

  const hasPlus = compact.startsWith("+");
  const digits = hasPlus ? compact.slice(1) : compact;

  if (/^[67]\d{7}$/.test(digits)) {
    return `591${digits}`;
  }
  if (/^591[67]\d{7}$/.test(digits)) {
    return digits;
  }
  if (hasPlus && !digits.startsWith("591") && digits.length >= 8 && digits.length <= 15) {
    return digits;
  }

  throw new Error(
    `Número de WhatsApp inválido: "${str}". Usa 8 dígitos (ej. 70000001) o prefijo internacional (ej. +54...).`
  );
}

export function formatPhoneForDisplay(phoneDigits) {
  if (!phoneDigits) {
    return "";
  }
  return `+${String(phoneDigits).replace(/^\+/, "")}`;
}

export function parseBulkList(text) {
  if (typeof text !== "string") {
    return [];
  }
  const lines = text.split(/\r?\n/);
  const out = [];

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) {
      continue;
    }
    let nombre = line;
    let rawPhone = "";

    const sepMatch = line.match(/^(.+?)\s*[,;:\t]\s*(.*)$/);
    const dashMatch = !sepMatch ? line.match(/^(.+?)\s+-\s*(.+)$/) : null;
    if (sepMatch) {
      nombre = sepMatch[1].trim();
      rawPhone = sepMatch[2].trim();
    } else if (dashMatch) {
      nombre = dashMatch[1].trim();
      rawPhone = dashMatch[2].trim();
    }

    if (!nombre) {
      throw new Error(`Línea inválida sin nombre: "${line}".`);
    }
    const telefono = rawPhone ? normalizeWhatsappPhone(rawPhone) : "";
    out.push({ id: makeId(), nombre, telefono });
  }

  if (out.length === 0) {
    throw new Error("Pega al menos un participante para importar.");
  }
  return out;
}

export function validateParticipants(participants) {
  if (!Array.isArray(participants) || participants.length < 3) {
    throw new Error("Agrega al menos 3 participantes para generar el sorteo.");
  }

  const seenNames = new Set();
  const seenPhones = new Set();

  for (const p of participants) {
    const nombre = typeof p?.nombre === "string" ? p.nombre.trim() : "";
    if (!nombre) {
      throw new Error("Todos los participantes deben tener un nombre.");
    }
    const lowerName = nombre.toLocaleLowerCase();
    if (seenNames.has(lowerName)) {
      throw new Error(`Hay un nombre duplicado: "${nombre}".`);
    }
    seenNames.add(lowerName);

    const telefono = normalizeWhatsappPhone(p?.telefono || "");
    if (telefono) {
      if (seenPhones.has(telefono)) {
        throw new Error(`El número +${telefono} está asignado a más de un participante.`);
      }
      seenPhones.add(telefono);
    }
  }
}

export function generateAssignments(participants, exclusions = [], randomIntFn = defaultRandomInt) {
  validateParticipants(participants);

  const n = participants.length;
  const blocked = new Set();
  for (const ex of exclusions || []) {
    if (ex && ex.giverId && ex.receiverId) {
      blocked.add(`${ex.giverId}=>${ex.receiverId}`);
    }
  }

  const options = new Array(n);
  for (let i = 0; i < n; i += 1) {
    const allowed = [];
    for (let j = 0; j < n; j += 1) {
      if (i === j) continue;
      if (blocked.has(`${participants[i].id}=>${participants[j].id}`)) continue;
      allowed.push(j);
    }
    if (allowed.length === 0) {
      throw new Error(
        `${participants[i].nombre} quedó sin nadie posible para regalar. Quita alguna restricción.`
      );
    }
    shuffle(allowed, randomIntFn);
    options[i] = allowed;
  }

  const order = Array.from({ length: n }, (_, i) => i);
  shuffle(order, randomIntFn);
  order.sort((a, b) => options[a].length - options[b].length);

  const chosen = new Array(n).fill(-1);
  const used = new Array(n).fill(false);

  function backtrack(step) {
    if (step === n) {
      return true;
    }
    const giverIdx = order[step];
    const candidates = options[giverIdx];
    for (let k = 0; k < candidates.length; k += 1) {
      const receiverIdx = candidates[k];
      if (!used[receiverIdx]) {
        used[receiverIdx] = true;
        chosen[giverIdx] = receiverIdx;
        if (backtrack(step + 1)) {
          return true;
        }
        used[receiverIdx] = false;
        chosen[giverIdx] = -1;
      }
    }
    return false;
  }

  if (!backtrack(0)) {
    throw new Error(
      "Con las restricciones actuales no hay un sorteo posible. Quita alguna restricción e intenta otra vez."
    );
  }

  return participants.map((giver, idx) => ({
    giver,
    receiver: participants[chosen[idx]]
  }));
}

function shuffle(arr, randomIntFn) {
  for (let i = arr.length - 1; i > 0; i -= 1) {
    const j = randomIntFn(i + 1);
    const tmp = arr[i];
    arr[i] = arr[j];
    arr[j] = tmp;
  }
}

export function buildParticipantLink(baseUrl, token) {
  const cleanBase = String(baseUrl || "").split("#")[0].split("?")[0];
  return `${cleanBase}?r=${encodeURIComponent(token)}`;
}

export function buildWhatsappUrl(phoneDigits, giverName, eventName, link) {
  const cleanEvent = typeof eventName === "string" && eventName.trim() ? eventName.trim() : "Amigo Secreto";
  const msg = `Hola ${giverName}! Abre tu enlace secreto para ver quién te tocó en ${cleanEvent}:\n${link}`;
  const digits = phoneDigits ? String(phoneDigits).replace(/^\+/, "") : "";
  return digits
    ? `https://wa.me/${digits}?text=${encodeURIComponent(msg)}`
    : `https://wa.me/?text=${encodeURIComponent(msg)}`;
}
