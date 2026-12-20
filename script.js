
const NativeRemote =
    window.Capacitor?.Plugins?.NsyncRemote ||
    window.Capacitor?.registerPlugin?.("NsyncRemote");

// ELEMENTS
const pinInput = document.getElementById("pin");
const statusEl = document.getElementById("status");
const toastEl = document.getElementById("toast");

const pinPanel = document.getElementById("pinPanel");
const connectionMessage =
    document.getElementById("connectionMessage");

const findTVButton = document.getElementById("findTV");
const scanMessage = document.getElementById("scanMessage");
const tvList = document.getElementById("tvList");

const connectButton = document.getElementById("connect");

const selectedTVPanel =
    document.getElementById("selectedTVPanel");

const selectedTVName =
    document.getElementById("selectedTVName");

const selectedTVIP =
    document.getElementById("selectedTVIP");

const clearSelectionButton =
    document.getElementById("clearSelection");


// APP STATE
let selectedTV = null;

let pairingStarted = false;
let paired = false;
let remoteConnected = false;

let discoveryListener = null;
let discoveryErrorListener = null;
let discoveryTimer = null;

let discoveryRunning = false;
let connecting = false;

const discoveredTVs = new Map();


// =====================================
// TOAST
// =====================================

function toast(message) {
    toastEl.textContent = message;
    toastEl.classList.add("show");

    clearTimeout(window.__toastTimer);

    window.__toastTimer = setTimeout(() => {
        toastEl.classList.remove("show");
    }, 3000);
}


// =====================================
// IP VALIDATION
// =====================================

function validIp(ip) {
    return /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/.test(ip);
}


// =====================================
// STATUS
// =====================================

function setStatus(message, color = "#ffb86b") {
    statusEl.textContent = message;
    statusEl.style.color = color;
}


// =====================================
// NATIVE PLUGIN
// =====================================

function getNativePlugin() {
    if (!NativeRemote) {
        toast("Open NSYNC Android app to connect.");
        return null;
    }

    return NativeRemote;
}


// =====================================
// ANDROID KEY CODES
// =====================================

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
    volup: 24,

    volumedown: 25,
    voldown: 25,

    power: 26,
    mute: 164,

    play: 85,
    pause: 85,
    playpause: 85,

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
    return KEY_CODES[normalizeCommand(command)] ?? null;
}


// =====================================
// SELECTED TV UI
// =====================================

function updateSelectedTVUI() {

    if (selectedTV) {

        selectedTVPanel.hidden = false;

        selectedTVName.textContent =
            selectedTV.name || "Android TV";

        selectedTVIP.textContent =
            selectedTV.host;

        connectButton.disabled = false;

        scanMessage.textContent =
            "TV selected. Press Connect to continue.";

    } else {

        selectedTVPanel.hidden = true;

        selectedTVName.textContent = "No TV selected";
        selectedTVIP.textContent = "";

        connectButton.disabled = true;

        if (!discoveryRunning) {
            scanMessage.textContent =
                "Find your TV and select a device.";
        }
    }
}


// =====================================
// SELECT TV
// =====================================

function selectTV(tv) {

    if (!tv || !validIp(tv.host)) {
        toast("Invalid TV address.");
        return;
    }

    // Store only the selected device.
    selectedTV = {
        name: tv.name || "Android TV",
        host: tv.host,
        port: tv.port
    };

    updateSelectedTVUI();

    // Update selected card appearance.
    document.querySelectorAll(".tv-device").forEach(card => {
        card.classList.toggle(
            "selected",
            card.dataset.host === selectedTV.host
        );
    });

    toast("Selected " + selectedTV.name);

    stopTVDiscovery();
}


// =====================================
// RENDER DISCOVERED TV
// =====================================

function renderTV(tv) {

    if (!tv || !tv.host || !validIp(tv.host)) {
        return;
    }

    // Avoid duplicate IP entries.
    if (discoveredTVs.has(tv.host)) {
        return;
    }

    discoveredTVs.set(tv.host, tv);

    const item = document.createElement("div");
    item.className = "tv-device";
    item.dataset.host = tv.host;

    const info = document.createElement("div");
    info.className = "tv-device-info";

    const name = document.createElement("strong");
    name.textContent = tv.name || "Android TV";

    const address = document.createElement("small");
    address.textContent = tv.host;

    info.appendChild(name);
    info.appendChild(address);

    const selectButton = document.createElement("button");

    selectButton.type = "button";
    selectButton.textContent = "Select";

    selectButton.addEventListener("click", () => {
        selectTV(tv);
    });

    item.appendChild(info);
    item.appendChild(selectButton);

    tvList.appendChild(item);

    scanMessage.textContent =
        discoveredTVs.size +
        " compatible TV(s) found. Select your TV.";
}


// =====================================
// STOP DISCOVERY
// =====================================

async function stopTVDiscovery() {

    clearTimeout(discoveryTimer);

    discoveryRunning = false;

    try {
        if (NativeRemote) {
            await NativeRemote.stopDiscovery();
        }
    } catch (error) {
        console.warn("Discovery stop:", error);
    }

    findTVButton.disabled = false;
    findTVButton.textContent = "🔍 Scan Again";
}


// =====================================
// REMOVE DISCOVERY LISTENERS
// =====================================

async function removeDiscoveryListeners() {

    if (discoveryListener) {
        await discoveryListener.remove();
        discoveryListener = null;
    }

    if (discoveryErrorListener) {
        await discoveryErrorListener.remove();
        discoveryErrorListener = null;
    }
}


// =====================================
// FIND TV
// =====================================

async function findTVs() {

    const plugin = getNativePlugin();

    if (!plugin || discoveryRunning || connecting) {
        return;
    }

    await stopTVDiscovery();

    await removeDiscoveryListeners();

    // Clear previous scan results and selection.
    selectedTV = null;
    discoveredTVs.clear();

    tvList.replaceChildren();

    updateSelectedTVUI();

    discoveryRunning = true;

    findTVButton.disabled = true;
    findTVButton.textContent = "Scanning...";

    scanMessage.textContent =
        "Searching for compatible Android TVs...";

    try {

        discoveryListener = await plugin.addListener(
            "tvFound",
            tv => {
                if (discoveryRunning) {
                    renderTV(tv);
                }
            }
        );

        discoveryErrorListener = await plugin.addListener(
            "discoveryError",
            event => {

                scanMessage.textContent =
                    event.message || "TV discovery failed.";

                stopTVDiscovery();
            }
        );

        await plugin.startDiscovery();

        scanMessage.textContent =
            "Scanning Wi-Fi network...";

        discoveryTimer = setTimeout(async () => {

            await stopTVDiscovery();

            if (discoveredTVs.size === 0) {

                scanMessage.textContent =
                    "No compatible TV found. Check Wi-Fi and try again.";

            } else {

                scanMessage.textContent =
                    discoveredTVs.size +
                    " TV(s) found. Select your TV.";

            }

        }, 15000);

    } catch (error) {

        await stopTVDiscovery();

        scanMessage.textContent =
            error.message || "Could not scan for TVs.";

        toast("TV discovery failed.");
    }
}


// =====================================
// FIND TV BUTTON
// =====================================

findTVButton.addEventListener("click", findTVs);


// =====================================
// CLEAR SELECTED TV
// =====================================

clearSelectionButton.addEventListener("click", () => {

    if (connecting) return;

    selectedTV = null;

    updateSelectedTVUI();

    document.querySelectorAll(".tv-device").forEach(card => {
        card.classList.remove("selected");
    });

    toast("TV selection cleared.");
});


// =====================================
// CONNECT TO SELECTED TV
// =====================================

connectButton.addEventListener("click", async () => {

    // Never use an unselected IP.
    if (!selectedTV) {
        toast("Please select a TV first.");
        return;
    }

    if (connecting) return;

    const plugin = getNativePlugin();

    if (!plugin) return;

    // Capture the exact selected device for this attempt.
    const targetTV = {
        name: selectedTV.name,
        host: selectedTV.host,
        port: selectedTV.port
    };

    if (!validIp(targetTV.host)) {
        toast("Selected TV IP is invalid.");
        return;
    }

    connecting = true;

    connectButton.disabled = true;
    findTVButton.disabled = true;

    try {

        pairingStarted = false;
        paired = false;
        remoteConnected = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus("CONNECTING...");

        connectionMessage.textContent =
            "Connecting to " + targetTV.name + "...";

        // Always pair with the selected TV IP.
        const result = await plugin.startPairing({
            host: targetTV.host
        });

        if (result.state !== "awaiting_pin") {
            throw new Error(
                result.message || "Pairing initialization failed."
            );
        }

        pairingStarted = true;

        pinPanel.hidden = false;

        setStatus("WAITING FOR PIN", "#63edbd");

        connectionMessage.textContent =
            "Enter the PIN shown on " + targetTV.name + ".";

        toast("Pairing request sent to " + targetTV.name);

    } catch (error) {

        setStatus("CONNECTION FAILED");

        connectionMessage.textContent =
            error.message || "Could not connect to selected TV.";

        toast(
            error.message || "Pairing failed."
        );

    } finally {

        connecting = false;

        connectButton.disabled = !selectedTV;
        findTVButton.disabled = false;

    }

});


// =====================================
// CONNECT REMOTE SESSION
// =====================================

async function connectRemoteSession(host) {

    const plugin = getNativePlugin();

    if (!plugin) {
        throw new Error("Native remote plugin unavailable.");
    }

    // Guard against accidentally connecting to another IP.
    if (!selectedTV || selectedTV.host !== host) {
        throw new Error("Selected TV changed. Select the TV again.");
    }

    setStatus("CONNECTING REMOTE...");

    connectionMessage.textContent =
        "Opening secure remote connection to selected TV...";

    const result = await plugin.connectRemote({
        host: selectedTV.host
    });

    if (!result || result.connected !== true) {
        throw new Error("Remote connection was not confirmed.");
    }

    remoteConnected = true;
    paired = true;

    setStatus("CONNECTED", "#63edbd");

    connectionMessage.textContent =
        "Connected to " + selectedTV.name + ".";

    toast("Connected to " + selectedTV.name);
}


// =====================================
// VERIFY PIN
// =====================================

document.getElementById("verify").addEventListener(
    "click",
    async () => {

        const pin = pinInput.value.trim().toUpperCase();

        if (!/^[0-9A-F]{6}$/.test(pin)) {
            toast("Enter the six-character hexadecimal PIN.");
            return;
        }

        if (!pairingStarted || !selectedTV) {
            toast("Select and connect to a TV first.");
            return;
        }

        const plugin = getNativePlugin();

        if (!plugin) return;

        const targetHost = selectedTV.host;

        try {

            setStatus("VERIFYING PIN...");

            connectionMessage.textContent =
                "Verifying selected TV PIN...";

            const result = await plugin.finishPairing({
                pin: pin
            });

            if (result.state !== "paired") {
                throw new Error(
                    result.message || "PIN verification failed."
                );
            }

            pairingStarted = false;

            pinPanel.hidden = true;
            pinInput.value = "";

            setStatus("PAIRED", "#63edbd");

            connectionMessage.textContent =
                "Pairing successful. Connecting remote...";

            toast("TV paired successfully.");

            // Connect only to the same selected IP.
            await connectRemoteSession(targetHost);

        } catch (error) {

            setStatus("CONNECTION FAILED");

            connectionMessage.textContent =
                error.message || "Could not connect remote.";

            toast(
                error.message || "Pairing or connection failed."
            );

        }
    }
);


// =====================================
// CANCEL PAIRING
// =====================================

document.getElementById("cancelPairing").addEventListener(
    "click",
    async () => {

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
                "Pairing cancelled. Select a TV to reconnect.";

            toast("Pairing cancelled.");

        } catch (error) {

            toast(
                error.message || "Could not cancel pairing."
            );

        }
    }
);


// =====================================
// PIN INPUT FILTER
// =====================================

pinInput.addEventListener("input", () => {

    pinInput.value = pinInput.value
        .toUpperCase()
        .replace(/[^0-9A-F]/g, "")
        .slice(0, 6);

});


// =====================================
// SEND REMOTE KEY
// =====================================

async function sendRemoteKey(command) {

    if (!selectedTV || !paired || !remoteConnected) {
        toast("Connect your selected TV first.");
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

        connectionMessage.textContent =
            "Remote connection lost. Reconnect to your selected TV.";

        toast(
            error.message || "Remote command failed."
        );

    }
}


// =====================================
// REMOTE BUTTON EVENTS
// =====================================

document.querySelectorAll("[data-cmd]").forEach(button => {

    button.addEventListener("click", async () => {

        await sendRemoteKey(button.dataset.cmd);

    });

});


// =====================================
// QUICK APP LAUNCH
// =====================================

const APP_NAMES = {
    youtube: "YouTube",
    netflix: "Netflix",
    hotstar: "Hotstar",
    vlc: "VLC"
};

document.querySelectorAll("[data-app]").forEach(button => {

    button.addEventListener("click", async () => {

        if (!selectedTV || !paired || !remoteConnected) {
            toast("Connect your selected TV first.");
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
                error.message || "Could not open " + appName
            );

        }

    });

});


// =====================================
// PAGE EXIT
// =====================================

window.addEventListener("pagehide", () => {

    if (remoteConnected && NativeRemote) {
        NativeRemote.disconnectRemote().catch(() => {});
    }

});


// =====================================
// INITIAL UI
// =====================================

updateSelectedTVUI();
setStatus("NOT CONNECTED");
