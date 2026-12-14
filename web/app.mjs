import {
  base64UrlEncode,
  decodeAssignmentToken,
  encodeAssignmentToken,
  extractTokenFromInput,
  sha256Bytes
} from "./crypto-link.mjs";
import {
  buildParticipantLink,
  buildWhatsappUrl,
  formatPhoneForDisplay,
  generateAssignments,
  normalizeWhatsappPhone,
  parseBulkList,
  validateParticipants
} from "./draw.mjs";

const STORAGE_KEY = "amigo_web_state_v1";
const TAP_WINDOW_MS = 2500;
const TAPS_REQUIRED = 5;

const textEncoder = new TextEncoder();

function makeLocalId() {
  if (typeof globalThis.crypto?.randomUUID === "function") {
    return globalThis.crypto.randomUUID();
  }
  const bytes = new Uint8Array(8);
  globalThis.crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

function hashText(str) {
  return base64UrlEncode(sha256Bytes(textEncoder.encode(String(str || ""))));
}

async function copyText(text) {
  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Fallback below
    }
  }
  const ta = document.createElement("textarea");
  ta.value = text;
  ta.setAttribute("readonly", "");
  ta.className = "sr-copy-tmp";
  document.body.appendChild(ta);
  ta.select();
  let ok = false;
  try {
    ok = document.execCommand("copy");
  } catch {
    ok = false;
  }
  document.body.removeChild(ta);
  return ok;
}

function getTokenFromLocation() {
  const searchParams = new URLSearchParams(window.location.search);
  const queryToken = searchParams.get("r");
  if (queryToken && queryToken.trim()) {
    return queryToken.trim();
  }
  const hash = window.location.hash.replace(/^#/, "");
  if (hash) {
    const hashParams = new URLSearchParams(hash);
    const hashToken = hashParams.get("r");
    if (hashToken && hashToken.trim()) {
      return hashToken.trim();
    }
  }
  return "";
}

function getEls() {
  return {
    viewReveal: document.getElementById("view-reveal"),
    viewHome: document.getElementById("view-home"),
    siteFooter: document.getElementById("site-footer"),

    revealCard: document.getElementById("reveal-card"),
    revealEvent: document.getElementById("reveal-event"),
    revealGreeting: document.getElementById("reveal-greeting"),
    revealValidWrap: document.getElementById("reveal-valid-wrap"),
    btnRevealToggle: document.getElementById("btn-reveal-toggle"),
    revealBox: document.getElementById("reveal-box"),
    revealName: document.getElementById("reveal-name"),
    revealNote: document.getElementById("reveal-note"),
    revealError: document.getElementById("reveal-error"),
    btnErrorHome: document.getElementById("btn-error-home"),

    formPasteLink: document.getElementById("form-paste-link"),
    inputPasteLink: document.getElementById("input-paste-link"),
    pasteError: document.getElementById("paste-error"),

    secretTrigger: document.getElementById("secret-admin-trigger"),
    panelAdmin: document.getElementById("panel-admin"),
    btnHideAdmin: document.getElementById("btn-hide-admin"),
    repoUpdateBanner: document.getElementById("repo-update-banner"),
    btnBannerReload: document.getElementById("btn-banner-reload"),
    inputEventName: document.getElementById("input-event-name"),
    inputEventNote: document.getElementById("input-event-note"),
    btnReloadRepo: document.getElementById("btn-reload-repo"),
    btnCopyJson: document.getElementById("btn-copy-json"),

    participantsHeading: document.getElementById("participants-heading"),
    inputPartName: document.getElementById("input-part-name"),
    inputPartPhone: document.getElementById("input-part-phone"),
    btnAddPart: document.getElementById("btn-add-part"),
    btnToggleBulk: document.getElementById("btn-toggle-bulk"),
    bulkPanel: document.getElementById("bulk-panel"),
    inputBulkList: document.getElementById("input-bulk-list"),
    btnImportBulk: document.getElementById("btn-import-bulk"),
    participantsList: document.getElementById("participants-list"),

    selectExclGiver: document.getElementById("select-excl-giver"),
    selectExclReceiver: document.getElementById("select-excl-receiver"),
    chkExclBoth: document.getElementById("chk-excl-both"),
    btnAddExcl: document.getElementById("btn-add-excl"),
    exclusionsList: document.getElementById("exclusions-list"),

    btnGenerateDraw: document.getElementById("btn-generate-draw"),
    adminStatus: document.getElementById("admin-status"),
    drawOutput: document.getElementById("draw-output"),
    drawProgress: document.getElementById("draw-progress"),
    drawLinksList: document.getElementById("draw-links-list"),
    btnClearDraw: document.getElementById("btn-clear-draw")
  };
}

const els = getEls();

let state = {
  evento: "Amigo Secreto",
  nota: "",
  participants: [],
  exclusions: [],
  drawLinks: [],
  repoSignature: "",
  dirtyFromRepo: false
};

let latestRepoPayload = null;
let latestRepoSignature = "";
let tapCount = 0;
let lastTapTime = 0;

function loadSavedState() {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (!parsed || !Array.isArray(parsed.participants)) return null;
    return {
      evento: typeof parsed.evento === "string" ? parsed.evento : "Amigo Secreto",
      nota: typeof parsed.nota === "string" ? parsed.nota : "",
      participants: parsed.participants.map((p) => ({
        id: typeof p.id === "string" && p.id ? p.id : makeLocalId(),
        nombre: typeof p.nombre === "string" ? p.nombre.trim() : "",
        telefono: typeof p.telefono === "string" ? p.telefono : ""
      })).filter((p) => p.nombre),
      exclusions: Array.isArray(parsed.exclusions) ? parsed.exclusions : [],
      drawLinks: Array.isArray(parsed.drawLinks) ? parsed.drawLinks : [],
      repoSignature: typeof parsed.repoSignature === "string" ? parsed.repoSignature : "",
      dirtyFromRepo: Boolean(parsed.dirtyFromRepo)
    };
  } catch {
    return null;
  }
}

function saveState() {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
  } catch {
    // Ignore quota errors cleanly
  }
}

function normalizeRepoData(data) {
  const evento = typeof data?.evento === "string" && data.evento.trim()
    ? data.evento.trim()
    : "Amigo Secreto";
  const nota = typeof data?.nota === "string" ? data.nota.trim() : "";
  const list = Array.isArray(data?.participantes) ? data.participantes : [];
  const participants = [];
  for (const item of list) {
    if (typeof item === "string") {
      const nombre = item.trim();
      if (nombre) participants.push({ id: makeLocalId(), nombre, telefono: "" });
      continue;
    }
    const nombre = typeof item?.nombre === "string" ? item.nombre.trim() : "";
    if (!nombre) continue;
    let telefono = "";
    try {
      telefono = normalizeWhatsappPhone(item?.telefono || "");
    } catch {
      telefono = "";
    }
    participants.push({ id: makeLocalId(), nombre, telefono });
  }
  return { evento, nota, participants };
}

async function fetchRepoJson() {
  const res = await fetch("./participantes.json", { cache: "no-store" });
  if (!res.ok) {
    throw new Error(`HTTP ${res.status}`);
  }
  const rawText = await res.text();
  const parsed = JSON.parse(rawText);
  return {
    data: normalizeRepoData(parsed),
    signature: hashText(rawText)
  };
}

function applyRepoData(repoData, signature) {
  state = {
    evento: repoData.evento,
    nota: repoData.nota,
    participants: repoData.participants,
    exclusions: [],
    drawLinks: [],
    repoSignature: signature,
    dirtyFromRepo: false
  };
  saveState();
  els.repoUpdateBanner.hidden = true;
}

function setAdminStatus(text, isError = false) {
  els.adminStatus.textContent = text || "";
  els.adminStatus.classList.toggle("error-msg", Boolean(isError));
}

function renderAdmin() {
  els.inputEventName.value = state.evento;
  els.inputEventNote.value = state.nota;

  renderParticipants();
  renderExclusionControls();
  renderExclusions();
  renderDrawLinks();
}

function renderParticipants() {
  els.participantsHeading.textContent = `Participantes (${state.participants.length})`;
  els.participantsList.replaceChildren();

  if (state.participants.length === 0) {
    const empty = document.createElement("li");
    empty.className = "row-sub";
    empty.textContent = "Aún no hay participantes. Agrega al menos 3.";
    els.participantsList.appendChild(empty);
    return;
  }

  for (const p of state.participants) {
    const li = document.createElement("li");
    li.className = "list-row";

    const info = document.createElement("div");
    info.className = "row-main";

    const nameEl = document.createElement("span");
    nameEl.className = "row-title";
    nameEl.textContent = p.nombre;
    info.appendChild(nameEl);

    if (p.telefono) {
      const phoneEl = document.createElement("span");
      phoneEl.className = "row-sub";
      phoneEl.textContent = formatPhoneForDisplay(p.telefono);
      info.appendChild(phoneEl);
    }

    const removeBtn = document.createElement("button");
    removeBtn.type = "button";
    removeBtn.className = "btn-remove";
    removeBtn.setAttribute("aria-label", `Quitar a ${p.nombre}`);
    removeBtn.textContent = "✕";
    removeBtn.addEventListener("click", () => {
      state.participants = state.participants.filter((x) => x.id !== p.id);
      state.exclusions = state.exclusions.filter((ex) => ex.giverId !== p.id && ex.receiverId !== p.id);
      state.dirtyFromRepo = true;
      saveState();
      renderAdmin();
      setAdminStatus(`Se quitó a ${p.nombre}.`);
    });

    li.append(info, removeBtn);
    els.participantsList.appendChild(li);
  }
}

function renderExclusionControls() {
  els.selectExclGiver.replaceChildren();
  els.selectExclReceiver.replaceChildren();

  if (state.participants.length === 0) {
    const opt1 = document.createElement("option");
    opt1.value = "";
    opt1.textContent = "Agrega participantes primero";
    const opt2 = opt1.cloneNode(true);
    els.selectExclGiver.appendChild(opt1);
    els.selectExclReceiver.appendChild(opt2);
    els.btnAddExcl.disabled = true;
    return;
  }

  for (const p of state.participants) {
    const optG = document.createElement("option");
    optG.value = p.id;
    optG.textContent = p.nombre;
    els.selectExclGiver.appendChild(optG);

    const optR = document.createElement("option");
    optR.value = p.id;
    optR.textContent = p.nombre;
    els.selectExclReceiver.appendChild(optR);
  }

  if (state.participants.length >= 2) {
    els.selectExclReceiver.selectedIndex = 1;
  }
  els.btnAddExcl.disabled = state.participants.length < 2;
}

function renderExclusions() {
  els.exclusionsList.replaceChildren();
  const byId = new Map(state.participants.map((p) => [p.id, p]));

  state.exclusions.forEach((ex, index) => {
    const giver = byId.get(ex.giverId);
    const receiver = byId.get(ex.receiverId);
    if (!giver || !receiver) return;

    const li = document.createElement("li");
    li.className = "list-row";

    const txt = document.createElement("span");
    txt.className = "row-sub";
    txt.textContent = `${giver.nombre} no puede regalar a ${receiver.nombre}`;

    const rm = document.createElement("button");
    rm.type = "button";
    rm.className = "btn-remove";
    rm.setAttribute("aria-label", "Quitar restricción");
    rm.textContent = "✕";
    rm.addEventListener("click", () => {
      state.exclusions.splice(index, 1);
      state.dirtyFromRepo = true;
      saveState();
      renderExclusions();
    });

    li.append(txt, rm);
    els.exclusionsList.appendChild(li);
  });
}

function renderDrawLinks() {
  if (!state.drawLinks || state.drawLinks.length === 0) {
    els.drawOutput.hidden = true;
    els.drawLinksList.replaceChildren();
    return;
  }

  els.drawOutput.hidden = false;
  const sentCount = state.drawLinks.filter((d) => d.sent).length;
  els.drawProgress.textContent = `${sentCount}/${state.drawLinks.length} enlaces enviados`;
  els.drawLinksList.replaceChildren();

  for (const item of state.drawLinks) {
    const li = document.createElement("li");
    li.className = "draw-row";

    const top = document.createElement("div");
    top.className = "draw-row-top";

    const info = document.createElement("div");
    info.className = "row-main";
    const nameEl = document.createElement("span");
    nameEl.className = "row-title";
    nameEl.textContent = item.giverName;
    info.appendChild(nameEl);

    if (item.giverPhone) {
      const phoneEl = document.createElement("span");
      phoneEl.className = "row-sub";
      phoneEl.textContent = formatPhoneForDisplay(item.giverPhone);
      info.appendChild(phoneEl);
    }

    const badge = document.createElement("span");
    badge.className = item.sent ? "chip-sent" : "chip-pending";
    badge.textContent = item.sent ? "✓ Enviado" : "Pendiente";

    top.append(info, badge);

    const actions = document.createElement("div");
    actions.className = "draw-row-actions";

    const link = buildParticipantLink(window.location.href, item.token);

    const btnWa = document.createElement("button");
    btnWa.type = "button";
    btnWa.className = "btn-whatsapp";
    btnWa.textContent = "WhatsApp";
    btnWa.addEventListener("click", () => {
      const waUrl = buildWhatsappUrl(item.giverPhone, item.giverName, state.evento, link);
      item.sent = true;
      saveState();
      renderDrawLinks();
      const popup = window.open(waUrl, "_blank", "noopener,noreferrer");
      if (!popup) {
        window.location.assign(waUrl);
      }
    });

    const btnCopy = document.createElement("button");
    btnCopy.type = "button";
    btnCopy.className = "btn-secondary";
    btnCopy.textContent = "Copiar enlace";
    btnCopy.addEventListener("click", async () => {
      const ok = await copyText(link);
      if (ok) {
        item.sent = true;
        saveState();
        renderDrawLinks();
        setAdminStatus(`Enlace secreto de ${item.giverName} copiado (el nombre va cifrado).`);
      } else {
        setAdminStatus(`No se pudo copiar automáticamente; usa el botón WhatsApp para ${item.giverName}.`, true);
      }
    });

    const btnSelf = document.createElement("button");
    btnSelf.type = "button";
    btnSelf.className = "btn-ghost";
    btnSelf.textContent = "Ver (si eres tú)";
    btnSelf.addEventListener("click", () => {
      const ok = window.confirm(
        `Solo abre este enlace si tú eres ${item.giverName}. ¿Confirmas que quieres ver en pantalla quién le tocó a ${item.giverName}?`
      );
      if (ok) {
        const popup = window.open(link, "_blank", "noopener,noreferrer");
        if (!popup) {
          history.pushState(null, "", link);
          syncRoute();
        }
      }
    });

    actions.append(btnWa, btnCopy, btnSelf);
    li.append(top, actions);
    els.drawLinksList.appendChild(li);
  }
}

function showAdminPanel(scrollIntoView = true) {
  els.panelAdmin.hidden = false;
  if (scrollIntoView) {
    els.panelAdmin.scrollIntoView({ behavior: "smooth", block: "start" });
  }
}

function hideAdminPanel() {
  els.panelAdmin.hidden = true;
  if (window.location.hash === "#organizador") {
    history.replaceState(null, "", `${window.location.pathname}${window.location.search}`);
  }
}

function setRevealedState(isRevealed) {
  els.revealCard.classList.toggle("is-revealed", isRevealed);
  els.revealBox.setAttribute("aria-hidden", String(!isRevealed));
  els.btnRevealToggle.textContent = isRevealed ? "Ocultar nombre" : "Descubrir mi Amigo Secreto";
}

function renderRevealMode(token) {
  els.viewHome.hidden = true;
  els.siteFooter.hidden = true;
  els.viewReveal.hidden = false;
  setRevealedState(false);

  try {
    const info = decodeAssignmentToken(token);
    els.revealError.hidden = true;
    els.revealValidWrap.hidden = false;
    els.revealEvent.textContent = info.eventName || "AMIGO SECRETO";
    els.revealGreeting.textContent = `Hola, ${info.giver}`;
    els.revealName.textContent = info.receiver;
    if (info.note) {
      els.revealNote.textContent = info.note;
      els.revealNote.hidden = false;
    } else {
      els.revealNote.textContent = "";
      els.revealNote.hidden = true;
    }
  } catch {
    els.revealValidWrap.hidden = true;
    els.revealEvent.textContent = "AMIGO SECRETO";
    els.revealGreeting.textContent = "Enlace inválido";
    els.revealError.hidden = false;
  }
}

function renderHomeMode() {
  els.viewReveal.hidden = true;
  els.viewHome.hidden = false;
  els.siteFooter.hidden = false;

  if (window.location.hash === "#organizador") {
    showAdminPanel(true);
  } else {
    els.panelAdmin.hidden = true;
  }
}

function syncRoute() {
  const token = getTokenFromLocation();
  if (token) {
    renderRevealMode(token);
  } else {
    renderHomeMode();
  }
}

function wireEvents() {
  els.btnRevealToggle.addEventListener("click", () => {
    const currentlyRevealed = els.revealCard.classList.contains("is-revealed");
    setRevealedState(!currentlyRevealed);
  });

  els.btnErrorHome.addEventListener("click", () => {
    history.pushState(null, "", window.location.pathname);
    syncRoute();
  });

  els.formPasteLink.addEventListener("submit", (event) => {
    event.preventDefault();
    const token = extractTokenFromInput(els.inputPasteLink.value);
    if (!token) {
      els.pasteError.textContent = "Pega el enlace o mensaje secreto que te enviaron.";
      els.pasteError.hidden = false;
      return;
    }
    try {
      decodeAssignmentToken(token);
      els.pasteError.hidden = true;
      els.inputPasteLink.value = "";
      const nextUrl = buildParticipantLink(window.location.href, token);
      history.pushState(null, "", nextUrl);
      syncRoute();
    } catch {
      els.pasteError.textContent = "Ese enlace o código no es válido o está incompleto.";
      els.pasteError.hidden = false;
    }
  });

  els.secretTrigger.addEventListener("click", () => {
    const now = Date.now();
    if (now - lastTapTime > TAP_WINDOW_MS) {
      tapCount = 0;
    }
    tapCount += 1;
    lastTapTime = now;
    if (tapCount >= TAPS_REQUIRED) {
      tapCount = 0;
      showAdminPanel(true);
    }
  });

  window.addEventListener("hashchange", () => {
    if (!getTokenFromLocation() && window.location.hash === "#organizador") {
      showAdminPanel(true);
    }
  });

  window.addEventListener("popstate", () => {
    syncRoute();
  });

  els.btnHideAdmin.addEventListener("click", hideAdminPanel);

  els.inputEventName.addEventListener("input", () => {
    state.evento = els.inputEventName.value;
    state.dirtyFromRepo = true;
    saveState();
  });

  els.inputEventNote.addEventListener("input", () => {
    state.nota = els.inputEventNote.value;
    state.dirtyFromRepo = true;
    saveState();
  });

  const handleReloadRepo = async () => {
    if (state.drawLinks.length > 0) {
      const ok = window.confirm(
        "¿Recargar participantes.json? Esto reemplazará tu lista local y borrará el sorteo actual en este navegador."
      );
      if (!ok) return;
    }
    try {
      const fresh = await fetchRepoJson();
      latestRepoPayload = fresh.data;
      latestRepoSignature = fresh.signature;
      applyRepoData(fresh.data, fresh.signature);
      renderAdmin();
      setAdminStatus(`Lista recargada desde participantes.json (${state.participants.length} participantes).`);
    } catch {
      setAdminStatus("No se pudo leer participantes.json desde el servidor.", true);
    }
  };

  els.btnReloadRepo.addEventListener("click", handleReloadRepo);
  els.btnBannerReload.addEventListener("click", handleReloadRepo);

  els.btnCopyJson.addEventListener("click", async () => {
    const exportObj = {
      evento: state.evento.trim() || "Amigo Secreto",
      nota: state.nota.trim(),
      participantes: state.participants.map((p) => ({
        nombre: p.nombre,
        telefono: p.telefono ? formatPhoneForDisplay(p.telefono) : ""
      }))
    };
    const jsonText = `${JSON.stringify(exportObj, null, 2)}\n`;
    const ok = await copyText(jsonText);
    if (ok) {
      setAdminStatus("JSON copiado. Pégalo en participantes.json dentro de tu repositorio si quieres guardarlo allí.");
    } else {
      setAdminStatus("No se pudo copiar al portapapeles en este navegador.", true);
    }
  });

  els.btnAddPart.addEventListener("click", () => {
    const nombre = els.inputPartName.value.trim();
    if (!nombre) {
      setAdminStatus("Escribe el nombre del participante.", true);
      return;
    }
    let telefono = "";
    try {
      telefono = normalizeWhatsappPhone(els.inputPartPhone.value);
    } catch (err) {
      setAdminStatus(err.message, true);
      return;
    }

    const lower = nombre.toLocaleLowerCase();
    if (state.participants.some((p) => p.nombre.toLocaleLowerCase() === lower)) {
      setAdminStatus(`Ya existe un participante llamado "${nombre}".`, true);
      return;
    }
    if (telefono && state.participants.some((p) => p.telefono === telefono)) {
      setAdminStatus(`El número ${formatPhoneForDisplay(telefono)} ya pertenece a otro participante.`, true);
      return;
    }

    state.participants.push({ id: makeLocalId(), nombre, telefono });
    state.dirtyFromRepo = true;
    saveState();
    els.inputPartName.value = "";
    els.inputPartPhone.value = "";
    renderAdmin();
    setAdminStatus(`${nombre} agregado. Total: ${state.participants.length}.`);
  });

  els.btnToggleBulk.addEventListener("click", () => {
    els.bulkPanel.hidden = !els.bulkPanel.hidden;
  });

  els.btnImportBulk.addEventListener("click", () => {
    let parsed;
    try {
      parsed = parseBulkList(els.inputBulkList.value);
    } catch (err) {
      setAdminStatus(err.message, true);
      return;
    }

    const combined = [...state.participants, ...parsed];
    try {
      const toValidate = combined.length < 3
        ? [...combined, ...Array.from({ length: 3 - combined.length }, (_, i) => ({
          id: `__tmp_${i}`,
          nombre: `__tmp_name_${i}`,
          telefono: ""
        }))]
        : combined;
      validateParticipants(toValidate);
    } catch (err) {
      setAdminStatus(err.message, true);
      return;
    }

    state.participants = combined;
    state.dirtyFromRepo = true;
    saveState();
    els.inputBulkList.value = "";
    els.bulkPanel.hidden = true;
    renderAdmin();
    setAdminStatus(`Se importaron ${parsed.length} participantes. Total: ${state.participants.length}.`);
  });

  els.btnAddExcl.addEventListener("click", () => {
    const gId = els.selectExclGiver.value;
    const rId = els.selectExclReceiver.value;
    if (!gId || !rId || gId === rId) {
      setAdminStatus("Elige dos personas distintas para la restricción.", true);
      return;
    }

    const addPair = (a, b) => {
      if (!state.exclusions.some((ex) => ex.giverId === a && ex.receiverId === b)) {
        state.exclusions.push({ giverId: a, receiverId: b });
      }
    };
    addPair(gId, rId);
    if (els.chkExclBoth.checked) {
      addPair(rId, gId);
    }
    state.dirtyFromRepo = true;
    saveState();
    renderExclusions();
    setAdminStatus("Restricción agregada.");
  });

  els.btnGenerateDraw.addEventListener("click", () => {
    if (state.drawLinks.some((d) => d.sent)) {
      const ok = window.confirm(
        "Ya marcaste enlaces como enviados. Si vuelves a sortear cambiarán las parejas anteriores. ¿Continuar?"
      );
      if (!ok) return;
    }

    let assignments;
    try {
      assignments = generateAssignments(state.participants, state.exclusions);
    } catch (err) {
      setAdminStatus(err.message, true);
      return;
    }

    const eventName = state.evento.trim() || "Amigo Secreto";
    const note = state.nota.trim();

    state.drawLinks = assignments.map(({ giver, receiver }) => ({
      giverId: giver.id,
      giverName: giver.nombre,
      giverPhone: giver.telefono || "",
      token: encodeAssignmentToken({
        giver: giver.nombre,
        receiver: receiver.nombre,
        eventName,
        note
      }),
      sent: false
    }));
    // No guardar jamás el receptor en claro
    assignments = null;

    saveState();
    renderDrawLinks();
    setAdminStatus(`Sorteo generado para ${state.drawLinks.length} participantes. Envía cada enlace por WhatsApp.`);
  });

  els.btnClearDraw.addEventListener("click", () => {
    if (state.drawLinks.some((d) => d.sent)) {
      const ok = window.confirm("¿Borrar el sorteo y sus enlaces guardados en este navegador?");
      if (!ok) return;
    }
    state.drawLinks = [];
    saveState();
    renderDrawLinks();
    setAdminStatus("Sorteo eliminado de la memoria de este navegador.");
  });
}

async function init() {
  const saved = loadSavedState();
  if (saved) {
    state = saved;
  }

  wireEvents();
  renderAdmin();
  syncRoute();

  try {
    const fresh = await fetchRepoJson();
    latestRepoPayload = fresh.data;
    latestRepoSignature = fresh.signature;

    if (!saved) {
      applyRepoData(latestRepoPayload, latestRepoSignature);
      renderAdmin();
    } else if (state.repoSignature !== latestRepoSignature) {
      if (!state.dirtyFromRepo && state.drawLinks.length === 0) {
        applyRepoData(latestRepoPayload, latestRepoSignature);
        renderAdmin();
      } else {
        els.repoUpdateBanner.hidden = false;
      }
    }
  } catch {
    // Si falla la lectura (por ejemplo sin servidor), conservamos el borrador local
  }
}

init();
