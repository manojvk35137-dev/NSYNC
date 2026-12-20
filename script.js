
const NativeRemote =
    window.Capacitor?.Plugins?.NsyncRemote ||
    window.Capacitor?.registerPlugin?.("NsyncRemote");

const ipInput = document.getElementById("ip");
const pinInput = document.getElementById("pin");

const statusEl = document.getElementById("status");
const toastEl = document.getElementById("toast");
const pinPanel = document.getElementById("pinPanel");
const connectionMessage = document.getElementById("connectionMessage");

let pairingStarted = false;
let paired = false;
let remoteConnected = false;
let currentTVIP = "";


// ===============================
// TOAST MESSAGE
// ===============================

function toast(message) {
    toastEl.textContent = message;
    toastEl.classList.add("show");

    clearTimeout(window.__toastTimer);

    window.__toastTimer = setTimeout(() => {
        toastEl.classList.remove("show");
    }, 3000);
}


// ===============================
// IP VALIDATION
// ===============================

function validIp(ip) {
    return /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/.test(ip);
}


// ===============================
// STATUS
// ===============================

function setStatus(message, color = "#ffb86b") {
    statusEl.textContent = message;
    statusEl.style.color = color;
}


// ===============================
// NATIVE PLUGIN
// ===============================

function getNativePlugin() {
    if (!NativeRemote) {
        toast("Open NSYNC Android app to connect.");
        return null;
    }

    return NativeRemote;
}


// ===============================
// ANDROID KEY CODES
// ===============================

const KEY_CODES = {
    up: 19,
    down: 20,
    left: 21,
    right: 22,

    center: 23,
    ok: 23,
    select: 23,

    home: 3,
    back: 4,

    volumeup: 24,
    "volume-up": 24,
    volup: 24,

    volumedown: 25,
    "volume-down": 25,
    voldown: 25,

    power: 26,
    mute: 164,

    play: 85,
    pause: 85,
    playpause: 85,
    "play-pause": 85,

    stop: 86,

    next: 87,
    fwd: 90,
    forward: 90,

    previous: 88,
    rev: 89,
    rewind: 89
};


function normalizeCommand(command) {
    return String(command || "")
        .trim()
        .toLowerCase()
        .replaceAll("_", "-")
        .replaceAll(" ", "");
}


function getKeyCode(command) {
    const normalized = normalizeCommand(command);

    if (KEY_CODES[normalized] !== undefined) {
        return KEY_CODES[normalized];
    }

    return null;
}


// ===============================
// CONNECT REMOTE SESSION
// ===============================

async function connectRemoteSession(ip) {
    const plugin = getNativePlugin();

    if (!plugin) {
        throw new Error("Native remote plugin unavailable.");
    }

    setStatus("CONNECTING REMOTE...");

    connectionMessage.textContent =
        "Opening secure Google TV remote connection...";

    const result = await plugin.connectRemote({
        host: ip
    });

    if (!result || result.connected !== true) {
        throw new Error("Remote connection was not confirmed.");
    }

    remoteConnected = true;
    paired = true;

    setStatus("CONNECTED", "#63edbd");

    connectionMessage.textContent =
        "NSYNC remote is connected to Google TV.";

    toast("Remote connected successfully.");
}


// ===============================
// START PAIRING
// ===============================

document.getElementById("connect").addEventListener("click", async () => {

    const ip = ipInput.value.trim();

    if (!validIp(ip)) {
        toast("Enter a valid TV IP address.");
        return;
    }

    const plugin = getNativePlugin();

    if (!plugin) return;

    try {

        currentTVIP = ip;

        setStatus("CONNECTING...");

        connectionMessage.textContent =
            "Connecting to Google TV...";

        pinPanel.hidden = true;

        pairingStarted = false;
        paired = false;
        remoteConnected = false;

        const result = await plugin.startPairing({
            host: ip
        });

        if (result.state === "awaiting_pin") {

            pairingStarted = true;

            pinPanel.hidden = false;

            setStatus("WAITING FOR PIN", "#63edbd");

            connectionMessage.textContent =
                "Enter the PIN displayed on your TV.";

            toast("TV pairing request sent.");

        } else {

            throw new Error(
                result.message || "Pairing initialization failed"
            );

        }

    } catch (error) {

        setStatus("CONNECTION FAILED");

        connectionMessage.textContent =
            error.message || "Could not connect to TV.";

        toast(error.message || "Pairing failed.");

    }

});


// ===============================
// VERIFY PIN
// ===============================

document.getElementById("verify").addEventListener("click", async () => {

    const pin = pinInput.value.trim().toUpperCase();

    if (!/^[0-9A-F]{6}$/.test(pin)) {
        toast("Enter the six-character hexadecimal PIN.");
        return;
    }

    if (!pairingStarted) {
        toast("Connect to TV first.");
        return;
    }

    const plugin = getNativePlugin();

    if (!plugin) return;

    try {

        setStatus("VERIFYING PIN...");

        connectionMessage.textContent =
            "Verifying TV PIN...";

        const result = await plugin.finishPairing({
            pin: pin
        });

        if (result.state !== "paired") {
            throw new Error(
                result.message || "PIN verification failed"
            );
        }

        pairingStarted = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus("PAIRED", "#63edbd");

        connectionMessage.textContent =
            "Pairing successful. Connecting remote...";

        toast("TV paired successfully.");

        await connectRemoteSession(currentTVIP);

    } catch (error) {

        setStatus("CONNECTION FAILED");

        connectionMessage.textContent =
            error.message || "Could not connect remote.";

        toast(
            error.message ||
            "Pairing or remote connection failed."
        );

    }

});


// ===============================
// CANCEL PAIRING
// ===============================

document.getElementById("cancelPairing").addEventListener("click", async () => {

    const plugin = getNativePlugin();

    if (!plugin) return;

    try {

        await plugin.cancelPairing();

        pairingStarted = false;
        paired = false;
        remoteConnected = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus("NOT CONNECTED");

        connectionMessage.textContent =
            "Pairing cancelled.";

        toast("Pairing cancelled.");

    } catch (error) {

        toast(
            error.message ||
            "Could not cancel pairing."
        );

    }

});


// ===============================
// PIN INPUT FILTER
// ===============================

pinInput.addEventListener("input", () => {

    pinInput.value = pinInput.value
        .toUpperCase()
        .replace(/[^0-9A-F]/g, "")
        .slice(0, 6);

});


// ===============================
// SEND REMOTE KEY
// ===============================

async function sendRemoteKey(command) {

    if (!paired || !remoteConnected) {
        toast("Connect your TV first.");
        return;
    }

    const plugin = getNativePlugin();

    if (!plugin) return;

    const keyCode = getKeyCode(command);

    if (keyCode === null) {
        toast("Unknown remote command: " + command);
        return;
    }

    try {

        await plugin.sendKey({
            keyCode: keyCode
        });

    } catch (error) {

        remoteConnected = false;

        setStatus("REMOTE DISCONNECTED");

        toast(
            error.message ||
            "Remote command failed."
        );

    }

}


// ===============================
// REMOTE BUTTON EVENTS
// ===============================

document.querySelectorAll("[data-cmd]").forEach(button => {

    button.addEventListener("click", async () => {

        const command = button.dataset.cmd;

        await sendRemoteKey(command);

    });

});


// ===============================
// QUICK APP LAUNCH
// ===============================

const APP_NAMES = {
    youtube: "YouTube",
    netflix: "Netflix",
    hotstar: "Hotstar",
    vlc: "VLC"
};


document.querySelectorAll("[data-app]").forEach(button => {

    button.addEventListener("click", async () => {

        if (!paired || !remoteConnected) {
            toast("Connect your TV first.");
            return;
        }

        const app = button.dataset.app;

        const appName = APP_NAMES[app];

        if (!appName) {
            toast("Unknown app.");
            return;
        }

        const plugin = getNativePlugin();

        if (!plugin) return;

        try {

            toast("Opening " + appName + " on TV...");

            await plugin.launchApp({
                app: app
            });

            toast(appName + " launch requested.");

        } catch (error) {

            toast(
                error.message ||
                "Could not open " + appName
            );

        }

    });

});


// ===============================
// DISCONNECT ON PAGE EXIT
// ===============================

window.addEventListener("pagehide", () => {

    if (remoteConnected && NativeRemote) {

        NativeRemote.disconnectRemote().catch(() => {});

    }

});
