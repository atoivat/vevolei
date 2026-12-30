(function () {
  const t = window.VEVOLEI_I18N;
  const HOLD_DURATION_MS = 3000;
  const TAP_DEBOUNCE_MS = 260;
  const RING_CIRCUMFERENCE = 2 * Math.PI * 38;
  const PIN_STORAGE_PREFIX = "vevolei_pin_";

  const el = {
    connDot: document.getElementById("conn-dot"),
    connLabel: document.getElementById("conn-label"),
    pinBtn: document.getElementById("pin-btn"),
    thermalBanner: document.getElementById("thermal-banner"),
    toast: document.getElementById("toast"),
    teamsGrid: document.getElementById("teams-grid"),
    labelRed: document.getElementById("label-red"),
    labelBlue: document.getElementById("label-blue"),
    scoreRed: document.getElementById("score-red"),
    scoreBlue: document.getElementById("score-blue"),
    resetBtn: document.getElementById("reset-btn"),
    clipBtn: document.getElementById("clip-btn"),
    clipProgress: document.getElementById("clip-progress"),
    clipBtnTitle: document.getElementById("clip-btn-title"),
    clipBtnSub: document.getElementById("clip-btn-sub"),
    pinModal: document.getElementById("pin-modal"),
    pinTitle: document.getElementById("pin-title"),
    pinDesc: document.getElementById("pin-desc"),
    pinForm: document.getElementById("pin-form"),
    pinInput: document.getElementById("pin-input"),
    pinError: document.getElementById("pin-error"),
    pinCancel: document.getElementById("pin-cancel"),
    pinSubmit: document.getElementById("pin-submit"),
    resetModal: document.getElementById("reset-modal"),
    resetTitle: document.getElementById("reset-title"),
    resetDesc: document.getElementById("reset-desc"),
    resetCancel: document.getElementById("reset-cancel"),
    resetConfirm: document.getElementById("reset-confirm"),
  };

  let state = {
    red: 0,
    blue: 0,
    sidesSwapped: false,
    cameraEnabled: false,
    clipDurationSec: 30,
    clipStatus: "idle",
    thermalWarning: "none",
    sessionId: "",
  };

  let ws = null;
  let reconnectTimer = null;
  let toastTimer = null;
  let pendingAction = null;
  let autoPromptedSessionId = null;
  let holdRaf = null;
  let holdStartedAt = 0;
  let holdActive = false;
  let lastClipStatus = "idle";

  function applyStaticText() {
    el.connLabel.textContent = t.connecting;
    el.labelRed.textContent = t.red;
    el.labelBlue.textContent = t.blue;
    el.resetBtn.textContent = t.reset;
    el.clipBtnTitle.textContent = t.hold3s;
    el.pinTitle.textContent = t.pinTitle;
    el.pinDesc.textContent = t.pinDesc;
    el.pinCancel.textContent = t.cancel;
    el.pinSubmit.textContent = t.unlock;
    el.resetTitle.textContent = t.resetTitle;
    el.resetDesc.textContent = t.resetDesc;
    el.resetCancel.textContent = t.cancel;
    el.resetConfirm.textContent = t.confirmReset;

    document.querySelectorAll(".score-btn").forEach((btn) => {
      const team = btn.dataset.team;
      const delta = Number(btn.dataset.delta);
      if (team === "red") {
        btn.setAttribute("aria-label", delta > 0 ? t.redPlus : t.redMinus);
      } else {
        btn.setAttribute("aria-label", delta > 0 ? t.bluePlus : t.blueMinus);
      }
    });
  }

  function vibrate(pattern) {
    try {
      if (typeof navigator.vibrate === "function") {
        navigator.vibrate(pattern);
      }
    } catch (_) {
      // Optional haptic feedback; ignore unsupported browsers.
    }
  }

  function generateUuid() {
    if (window.crypto && typeof window.crypto.randomUUID === "function") {
      return window.crypto.randomUUID();
    }
    const bytes = new Uint8Array(16);
    if (window.crypto && typeof window.crypto.getRandomValues === "function") {
      window.crypto.getRandomValues(bytes);
    } else {
      for (let i = 0; i < 16; i += 1) {
        bytes[i] = Math.floor(Math.random() * 256);
      }
    }
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  }

  function pinKey() {
    return `${PIN_STORAGE_PREFIX}${state.sessionId || "default"}`;
  }

  function getStoredPin() {
    try {
      return localStorage.getItem(pinKey()) || "";
    } catch (_) {
      return "";
    }
  }

  function setStoredPin(pin) {
    try {
      if (pin) {
        localStorage.setItem(pinKey(), pin);
      } else {
        localStorage.removeItem(pinKey());
      }
    } catch (_) {
      // Ignore storage quota / privacy mode errors.
    }
    updatePinButton();
  }

  function cleanupOldSessionPins(activeSessionId) {
    if (!activeSessionId) return;
    try {
      const keepKey = `${PIN_STORAGE_PREFIX}${activeSessionId}`;
      const toRemove = [];
      for (let i = 0; i < localStorage.length; i += 1) {
        const k = localStorage.key(i);
        if (k && k.startsWith(PIN_STORAGE_PREFIX) && k !== keepKey) {
          toRemove.push(k);
        }
      }
      toRemove.forEach((k) => localStorage.removeItem(k));
    } catch (_) {
      // Ignore.
    }
  }

  function updatePinButton() {
    el.pinBtn.textContent = getStoredPin().length === 4 ? t.pinBtnSet : t.pinBtn;
  }

  function showToast(msg, durationMs = 2200) {
    el.toast.textContent = msg;
    el.toast.classList.remove("hidden");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.toast.classList.add("hidden"), durationMs);
  }

  function setConnectionStatus(status) {
    el.connDot.classList.remove("online", "offline");
    if (status === "online") {
      el.connDot.classList.add("online");
      el.connLabel.textContent = t.online;
    } else if (status === "offline") {
      el.connDot.classList.add("offline");
      el.connLabel.textContent = t.offline;
    } else {
      el.connLabel.textContent = t.connecting;
    }
  }

  function renderState(next) {
    if (!next) return;
    const prevSession = state.sessionId;
    state = next;
    if (next.sessionId && next.sessionId !== prevSession) {
      cleanupOldSessionPins(next.sessionId);
    }

    // Prompt PIN once automatically on first access when no valid PIN is stored for this session.
    if (
      state.sessionId &&
      autoPromptedSessionId !== state.sessionId &&
      !/^\d{4}$/.test(getStoredPin()) &&
      el.pinModal.classList.contains("hidden")
    ) {
      autoPromptedSessionId = state.sessionId;
      openPinModal("", null);
    }

    el.scoreRed.textContent = String(state.red);
    el.scoreBlue.textContent = String(state.blue);
    el.teamsGrid.classList.toggle("swapped", Boolean(state.sidesSwapped));
    updatePinButton();

    // Thermal warning banner
    el.thermalBanner.classList.remove("hidden", "banner-warn", "banner-critical");
    if (state.thermalWarning === "critical") {
      el.thermalBanner.classList.add("banner-critical");
      el.thermalBanner.textContent = t.thermalCritical;
    } else if (state.thermalWarning === "severe") {
      el.thermalBanner.classList.add("banner-warn");
      el.thermalBanner.textContent = t.thermalSevere;
    } else if (state.thermalWarning === "moderate") {
      el.thermalBanner.classList.add("banner-warn");
      el.thermalBanner.textContent = t.thermalModerate;
    } else {
      el.thermalBanner.classList.add("hidden");
    }

    // Clip button state
    if (!state.cameraEnabled) {
      el.clipBtn.classList.add("disabled");
      el.clipBtnTitle.textContent = t.camOff;
      el.clipBtnSub.textContent = t.clipLabel(state.clipDurationSec);
    } else if (state.clipStatus === "saving") {
      el.clipBtn.classList.add("disabled");
      el.clipBtnTitle.textContent = t.saving;
      el.clipBtnSub.textContent = t.clipLabel(state.clipDurationSec);
    } else {
      el.clipBtn.classList.remove("disabled");
      el.clipBtnTitle.textContent = t.hold3s;
      el.clipBtnSub.textContent = t.clipLabel(state.clipDurationSec);
    }

    if (state.clipStatus !== lastClipStatus) {
      if (state.clipStatus === "saving") showToast(t.saving, 3000);
      if (state.clipStatus === "saved") {
        showToast(t.saved);
        vibrate([40, 40, 60]);
      }
      if (state.clipStatus === "failed") showToast(t.saveFailed);
      lastClipStatus = state.clipStatus;
    }
  }

  function openPinModal(errorMsg = "", actionToRetry = null) {
    pendingAction = actionToRetry;
    el.pinInput.value = "";
    if (errorMsg) {
      el.pinError.textContent = errorMsg;
      el.pinError.classList.remove("hidden");
    } else {
      el.pinError.classList.add("hidden");
    }
    el.pinModal.classList.remove("hidden");
    setTimeout(() => el.pinInput.focus(), 40);
  }

  function closePinModal() {
    el.pinModal.classList.add("hidden");
    pendingAction = null;
  }

  async function postCommand(path, body, retryAction) {
    const pin = getStoredPin();
    if (!/^\d{4}$/.test(pin)) {
      openPinModal("", retryAction);
      return;
    }
    try {
      const res = await fetch(path, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          ...body,
          pin,
          idempotencyKey: generateUuid(),
        }),
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        if (data.state) renderState(data.state);
        return true;
      }
      if (res.status === 401 || data.error === "invalid_pin") {
        setStoredPin("");
        openPinModal(t.pinInvalid, retryAction);
        return false;
      }
      if (res.status === 429 || data.error === "pin_locked_out") {
        const wait = data.retryAfterSec || 30;
        openPinModal(t.pinLocked(wait), null);
        return false;
      }
      if (data.error === "camera_disabled") {
        showToast(t.camOff);
        return false;
      }
      showToast(data.message || t.networkError);
      return false;
    } catch (_) {
      showToast(t.networkError);
      return false;
    }
  }

  function sendScore(team, delta, button) {
    if (button) {
      button.disabled = true;
      setTimeout(() => { button.disabled = false; }, TAP_DEBOUNCE_MS);
    }
    vibrate(15);
    const run = () => postCommand("/api/score", { team, delta }, run);
    run();
  }

  function sendReset() {
    vibrate(30);
    const run = () => postCommand("/api/reset", {}, run);
    run();
  }

  function sendClipSave() {
    if (!state.cameraEnabled || state.clipStatus === "saving") {
      showToast(state.cameraEnabled ? t.saving : t.camOff);
      return;
    }
    vibrate([30, 30, 50]);
    const run = () => postCommand("/api/clip/save", {}, run);
    run();
  }

  function resetHoldRing() {
    holdActive = false;
    if (holdRaf) cancelAnimationFrame(holdRaf);
    holdRaf = null;
    el.clipProgress.style.strokeDashoffset = String(RING_CIRCUMFERENCE);
  }

  function startHold(e) {
    e.preventDefault();
    if (!state.cameraEnabled || state.clipStatus === "saving") {
      showToast(state.cameraEnabled ? t.saving : t.camOff);
      return;
    }
    resetHoldRing();
    holdActive = true;
    holdStartedAt = performance.now();

    const step = (now) => {
      if (!holdActive) return;
      const elapsed = now - holdStartedAt;
      const progress = Math.min(1, elapsed / HOLD_DURATION_MS);
      el.clipProgress.style.strokeDashoffset = String(RING_CIRCUMFERENCE * (1 - progress));
      if (progress >= 1) {
        resetHoldRing();
        sendClipSave();
        return;
      }
      holdRaf = requestAnimationFrame(step);
    };
    holdRaf = requestAnimationFrame(step);
  }

  async function fetchState() {
    try {
      const res = await fetch("/api/state", { cache: "no-store" });
      if (res.ok) {
        renderState(await res.json());
      }
    } catch (_) {
      // Ignored; WebSocket reconnect handles recovery.
    }
  }

  function connectWs() {
    clearTimeout(reconnectTimer);
    if (ws) {
      try { ws.close(); } catch (_) {}
      ws = null;
    }
    const protocol = location.protocol === "https:" ? "wss:" : "ws:";
    const url = `${protocol}//${location.host}/ws`;
    try {
      ws = new WebSocket(url);
    } catch (_) {
      setConnectionStatus("offline");
      reconnectTimer = setTimeout(connectWs, 1500);
      return;
    }

    ws.onopen = () => {
      setConnectionStatus("online");
      fetchState();
    };

    ws.onmessage = (event) => {
      try {
        renderState(JSON.parse(event.data));
      } catch (_) {
        // Ignore malformed payloads.
      }
    };

    ws.onerror = () => {
      setConnectionStatus("offline");
    };

    ws.onclose = () => {
      setConnectionStatus("offline");
      reconnectTimer = setTimeout(connectWs, 1500);
    };
  }

  // Event bindings
  document.querySelectorAll(".score-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      sendScore(btn.dataset.team, Number(btn.dataset.delta), btn);
    });
  });

  el.pinBtn.addEventListener("click", () => openPinModal("", null));
  el.pinCancel.addEventListener("click", closePinModal);
  el.pinForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    const candidate = el.pinInput.value.trim();
    if (!/^\d{4}$/.test(candidate)) {
      el.pinError.textContent = t.pinFormat;
      el.pinError.classList.remove("hidden");
      return;
    }

    el.pinSubmit.disabled = true;
    try {
      const res = await fetch("/api/auth", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ pin: candidate }),
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        if (data.state) renderState(data.state);
        setStoredPin(candidate);
        const retry = pendingAction;
        closePinModal();
        if (retry) retry();
        return;
      }
      if (res.status === 401 || data.error === "invalid_pin") {
        el.pinError.textContent = t.pinInvalid;
        el.pinError.classList.remove("hidden");
        el.pinInput.value = "";
        el.pinInput.focus();
        return;
      }
      if (res.status === 429 || data.error === "pin_locked_out") {
        const wait = data.retryAfterSec || 30;
        el.pinError.textContent = t.pinLocked(wait);
        el.pinError.classList.remove("hidden");
        return;
      }
      el.pinError.textContent = data.message || t.networkError;
      el.pinError.classList.remove("hidden");
    } catch (_) {
      el.pinError.textContent = t.networkError;
      el.pinError.classList.remove("hidden");
    } finally {
      el.pinSubmit.disabled = false;
    }
  });

  el.resetBtn.addEventListener("click", () => {
    el.resetModal.classList.remove("hidden");
  });
  el.resetCancel.addEventListener("click", () => {
    el.resetModal.classList.add("hidden");
  });
  el.resetConfirm.addEventListener("click", () => {
    el.resetModal.classList.add("hidden");
    sendReset();
  });

  el.clipBtn.addEventListener("pointerdown", startHold);
  el.clipBtn.addEventListener("pointerup", resetHoldRing);
  el.clipBtn.addEventListener("pointerleave", resetHoldRing);
  el.clipBtn.addEventListener("pointercancel", resetHoldRing);
  el.clipBtn.addEventListener("contextmenu", (e) => e.preventDefault());

  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) {
      fetchState();
      if (!ws || ws.readyState !== WebSocket.OPEN) connectWs();
    }
  });

  applyStaticText();
  el.clipProgress.style.strokeDasharray = String(RING_CIRCUMFERENCE);
  el.clipProgress.style.strokeDashoffset = String(RING_CIRCUMFERENCE);
  fetchState();
  connectWs();
})();
