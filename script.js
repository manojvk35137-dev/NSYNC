
/* ==========================================
   NSYNC UNIVERSAL TV REMOTE
   Capacitor 7 Native Plugin
   TV Discovery + Pairing + Remote + Protect
========================================== */

import { Capacitor, registerPlugin } from "@capacitor/core";

const NsyncRemote = registerPlugin("NsyncRemote");

let NativeRemote = null;

function getNativePlugin(showError = true) {
    if (!Capacitor.isNativePlatform()) {
        if (showError) {
            toast("Open the installed NSYNC Android APK to connect.");
        }
        return null;
    }

    NativeRemote = NsyncRemote;
    return NativeRemote;
}

// ==========================================
// ELEMENTS
// ==========================================

const pinInput = document.getElementById("pin");
const statusEl = document.getElementById("status");
const toastEl = document.getElementById("toast");

const pinPanel = document.getElementById("pinPanel");
const connectionMessage = document.getElementById("connectionMessage");

const findTVButton = document.getElementById("findTV");
const scanMessage = document.getElementById("scanMessage");
const tvList = document.getElementById("tvList");

const connectButton = document.getElementById("connect");

const selectedTVPanel = document.getElementById("selectedTVPanel");
const selectedTVName = document.getElementById("selectedTVName");
const selectedTVIP = document.getElementById("selectedTVIP");

const clearSelectionButton = document.getElementById("clearSelection");

const protectToggle = document.getElementById("protectToggle");
const protectStatus = document.getElementById("protectStatus");
const protectButtonText = document.getElementById("protectButtonText");
const protectNote = document.getElementById("protectNote");

const remoteDot = document.getElementById("remoteDot");

const verifyButton = document.getElementById("verify");
const cancelPairingButton = document.getElementById("cancelPairing");

// ==========================================
// APP STATE
// ==========================================

let selectedTV = null;

let pairingStarted = false;
let paired = false;
let remoteConnected = false;

let discoveryListener = null;
let discoveryErrorListener = null;
let protectListener = null;

let discoveryTimer = null;

let discoveryRunning = false;
let connecting = false;

let protectEnabled = false;
let protectBusy = false;

let initialized = false;

const discoveredTVs = new Map();

// ==========================================
// SAFE ELEMENT CHECK
// ==========================================

function requireElements() {
    const required = {
        pinInput,
        statusEl,
        toastEl,
        pinPanel,
        connectionMessage,
        findTVButton,
        scanMessage,
        tvList,
        connectButton,
        selectedTVPanel,
        selectedTVName,
        selectedTVIP,
        clearSelectionButton,
        protectToggle,
        protectStatus,
        protectButtonText,
        protectNote,
        remoteDot,
        verifyButton,
        cancelPairingButton
    };

    const missing = Object.entries(required)
        .filter(([, element]) => !element)
        .map(([name]) => name);

    if (missing.length) {
        console.error("NSYNC missing HTML elements:", missing);
        return false;
    }

    return true;
}

// ==========================================
// TOAST
// ==========================================

function toast(message) {
    if (!toastEl) {
        console.log(message);
        return;
    }

    toastEl.textContent = message;
    toastEl.classList.add("show");

    clearTimeout(window.__toastTimer);

    window.__toastTimer = setTimeout(() => {
        toastEl.classList.remove("show");
    }, 3000);
}

// ==========================================
// IP VALIDATION
// ==========================================

function validIp(ip) {
    return /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/.test(ip);
}

// ==========================================
// STATUS
// ==========================================

function setStatus(message, color = "#ffb86b") {
    if (!statusEl) return;

    statusEl.textContent = message;
    statusEl.style.color = color;
}

// ==========================================
// ANDROID KEY CODES
// ==========================================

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
        .replaceAll(" ", "")
        .replaceAll("-", "");
}

function getKeyCode(command) {
    return KEY_CODES[normalizeCommand(command)] ?? null;
}

// ==========================================
// SELECTED TV UI
// ==========================================

function updateSelectedTVUI() {
    if (!selectedTV) {
        selectedTVPanel.hidden = true;

        selectedTVName.textContent = "No TV selected";
        selectedTVIP.textContent = "";

        connectButton.disabled = true;

        if (!discoveryRunning) {
            scanMessage.textContent =
                "Find your TV and select a device.";
        }

        return;
    }

    selectedTVPanel.hidden = false;

    selectedTVName.textContent =
        selectedTV.name || "Android TV";

    selectedTVIP.textContent = selectedTV.host;

    connectButton.disabled =
        protectEnabled || connecting;

    scanMessage.textContent =
        "TV selected. Press Connect to continue.";
}

// ==========================================
// SELECT TV
// ==========================================

function selectTV(tv) {
    if (protectEnabled) {
        toast("Disable Protect Mode before connecting.");
        return;
    }

    if (!tv || !validIp(tv.host)) {
        toast("Invalid TV address.");
        return;
    }

    selectedTV = {
        name: tv.name || "Android TV",
        host: tv.host,
        port: tv.port
    };

    updateSelectedTVUI();

    document.querySelectorAll(".tv-device").forEach(card => {
        card.classList.toggle(
            "selected",
            card.dataset.host === selectedTV.host
        );
    });

    toast("Selected " + selectedTV.name);

    stopTVDiscovery();
}

// ==========================================
// RENDER DISCOVERED TV
// ==========================================

function renderTV(tv) {
    if (!tv || !tv.host || !validIp(tv.host)) return;

    if (discoveredTVs.has(tv.host)) return;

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

// ==========================================
// REMOVE DISCOVERY LISTENERS
// ==========================================

async function removeDiscoveryListeners() {
    if (discoveryListener) {
        try {
            await discoveryListener.remove();
        } catch (error) {
            console.warn(error);
        }

        discoveryListener = null;
    }

    if (discoveryErrorListener) {
        try {
            await discoveryErrorListener.remove();
        } catch (error) {
            console.warn(error);
        }

        discoveryErrorListener = null;
    }
}

// ==========================================
// STOP DISCOVERY
// ==========================================

async function stopTVDiscovery() {
    clearTimeout(discoveryTimer);

    discoveryRunning = false;

    const plugin = getNativePlugin(false);

    try {
        if (plugin) {
            await plugin.stopDiscovery();
        }
    } catch (error) {
        console.warn("Discovery stop:", error);
    }

    findTVButton.disabled = protectEnabled || connecting;
    findTVButton.textContent = "🔍 Scan Again";
}

// ==========================================
// FIND TV
// ==========================================

async function findTVs() {
    const plugin = getNativePlugin();

    if (!plugin || discoveryRunning || connecting) return;

    if (protectEnabled) {
        toast("Disable Protect Mode first.");
        return;
    }

    await stopTVDiscovery();
    await removeDiscoveryListeners();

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
                if (discoveryRunning && !protectEnabled) {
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

        scanMessage.textContent = "Scanning Wi-Fi network...";

        discoveryTimer = setTimeout(async () => {
            await stopTVDiscovery();

            if (discoveredTVs.size === 0) {
                scanMessage.textContent =
                    "No compatible TV found. Check Wi-Fi and try again.";
            } else {
                scanMessage.textContent =
                    discoveredTVs.size + " TV(s) found. Select your TV.";
            }
        }, 15000);

    } catch (error) {
        await stopTVDiscovery();

        scanMessage.textContent =
            error.message || "Could not scan for TVs.";

        toast(error.message || "TV discovery failed.");
    }
}

// ==========================================
// FIND TV BUTTON
// ==========================================

findTVButton.addEventListener("click", findTVs);

// ==========================================
// CLEAR SELECTED TV
// ==========================================

clearSelectionButton.addEventListener("click", () => {
    if (connecting || protectEnabled) return;

    selectedTV = null;

    updateSelectedTVUI();

    document.querySelectorAll(".tv-device").forEach(card => {
        card.classList.remove("selected");
    });

    toast("TV selection cleared.");
});

// ==========================================
// CONNECT TO SELECTED TV
// ==========================================

connectButton.addEventListener("click", async () => {
    if (protectEnabled) {
        toast("Disable Protect Mode before connecting.");
        return;
    }

    if (!selectedTV) {
        toast("Please select a TV first.");
        return;
    }

    if (connecting) return;

    const plugin = getNativePlugin();

    if (!plugin) return;

    const targetTV = {
        name: selectedTV.name,
        host: selectedTV.host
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

        // Connect only to the selected TV IP.
        const result = await plugin.startPairing({
            host: targetTV.host
        });

        if (protectEnabled) {
            throw new Error("TV Protect Mode is enabled.");
        }

        if (!result || result.state !== "awaiting_pin") {
            throw new Error(
                result?.message || "Pairing initialization failed."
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

        toast(error.message || "Pairing failed.");

    } finally {
        connecting = false;

        connectButton.disabled =
            !selectedTV || protectEnabled;

        findTVButton.disabled = protectEnabled;
    }
});

// ==========================================
// CONNECT REMOTE SESSION
// ==========================================

async function connectRemoteSession(host) {
    const plugin = getNativePlugin();

    if (!plugin) {
        throw new Error("Native remote plugin unavailable.");
    }

    if (protectEnabled) {
        throw new Error("TV Protect Mode is enabled.");
    }

    if (!selectedTV || selectedTV.host !== host) {
        throw new Error("Selected TV changed. Select the TV again.");
    }

    setStatus("CONNECTING REMOTE...");

    connectionMessage.textContent =
        "Opening secure remote connection to selected TV...";

    const result = await plugin.connectRemote({
        host: selectedTV.host
    });

    if (protectEnabled) {
        throw new Error("TV Protect Mode is enabled.");
    }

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

// ==========================================
// VERIFY PIN
// ==========================================

verifyButton.addEventListener("click", async () => {
    const pin = pinInput.value.trim().toUpperCase();

    if (protectEnabled) {
        toast("TV Protect Mode is enabled.");
        return;
    }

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

        if (protectEnabled) {
            throw new Error("TV Protect Mode is enabled.");
        }

        if (!result || result.state !== "paired") {
            throw new Error(
                result?.message || "PIN verification failed."
            );
        }

        pairingStarted = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus("PAIRED", "#63edbd");

        connectionMessage.textContent =
            "Pairing successful. Connecting remote...";

        toast("TV paired successfully.");

        await connectRemoteSession(targetHost);

    } catch (error) {
        setStatus("CONNECTION FAILED");

        connectionMessage.textContent =
            error.message || "Could not connect remote.";

        toast(error.message || "Pairing or connection failed.");
    }
});

// ==========================================
// CANCEL PAIRING
// ==========================================

cancelPairingButton.addEventListener("click", async () => {
    const plugin = getNativePlugin();

    if (!plugin) return;

    try {
        await plugin.cancelPairing();

        pairingStarted = false;
        paired = false;
        remoteConnected = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus(
            protectEnabled ? "PROTECTED" : "NOT CONNECTED",
            protectEnabled ? "#63edbd" : "#ffb86b"
        );

        connectionMessage.textContent =
            "Pairing cancelled. Select a TV to reconnect.";

        toast("Pairing cancelled.");

    } catch (error) {
        toast(error.message || "Could not cancel pairing.");
    }
});

// ==========================================
// PIN INPUT FILTER
// ==========================================

pinInput.addEventListener("input", () => {
    pinInput.value = pinInput.value
        .toUpperCase()
        .replace(/[^0-9A-F]/g, "")
        .slice(0, 6);
});

// ==========================================
// SEND REMOTE KEY
// ==========================================

async function sendRemoteKey(command) {
    if (protectEnabled) {
        toast("Protect Mode is ON. Remote commands blocked.");
        return;
    }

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
        paired = false;

        setStatus("REMOTE DISCONNECTED");

        connectionMessage.textContent =
            "Remote connection lost. Reconnect to your selected TV.";

        toast(error.message || "Remote command failed.");
    }
}

// ==========================================
// REMOTE BUTTON EVENTS
// ==========================================

document.querySelectorAll("[data-cmd]").forEach(button => {
    button.addEventListener("click", async () => {
        await sendRemoteKey(button.dataset.cmd);
    });
});

// ==========================================
// QUICK APP LAUNCH
// ==========================================

const APP_NAMES = {
    youtube: "YouTube",
    netflix: "Netflix",
    hotstar: "Hotstar",
    vlc: "VLC"
};

document.querySelectorAll("[data-app]").forEach(button => {
    button.addEventListener("click", async () => {
        if (protectEnabled) {
            toast("Protect Mode is ON. App launch blocked.");
            return;
        }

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
            toast(error.message || "Could not open " + appName);
        }
    });
});

// ==========================================
// TV PROTECT MODE UI
// ==========================================

function updateProtectUI(enabled) {
    protectEnabled = enabled;

    protectToggle.classList.toggle("active", enabled);

    protectToggle.setAttribute(
        "aria-pressed",
        String(enabled)
    );

    protectButtonText.textContent = enabled ? "ON" : "OFF";

    protectStatus.textContent =
        enabled ? "Protection is ACTIVE" : "Protection is OFF";

    protectNote.textContent =
        enabled
            ? "NSYNC remote commands are blocked."
            : "Remote commands are allowed.";

    if (enabled) {
        pairingStarted = false;
        paired = false;
        remoteConnected = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus("PROTECTED", "#63edbd");

        connectionMessage.textContent =
            "TV Protect Mode is ON. Remote operation is blocked.";

        remoteDot.style.background = "#63edbd";
        remoteDot.style.boxShadow =
            "0 0 12px rgba(99,237,189,.7)";

        if (discoveryRunning) {
            stopTVDiscovery();
        }

    } else {
        setStatus("NOT CONNECTED");

        connectionMessage.textContent =
            "Protection disabled. Connect to your selected TV.";

        remoteDot.style.background = "#ffad5c";
        remoteDot.style.boxShadow =
            "0 0 10px rgba(255,173,92,.5)";
    }

    findTVButton.disabled = enabled || connecting;

    connectButton.disabled =
        enabled || !selectedTV || connecting;

    clearSelectionButton.disabled = enabled;

    document.querySelectorAll("[data-cmd], [data-app]")
        .forEach(button => {
            button.classList.toggle(
                "protected-control",
                enabled
            );
        });
}

// ==========================================
// LOAD PROTECT STATUS
// ==========================================

async function loadProtectStatus() {
    const plugin = getNativePlugin(false);

    if (!plugin) {
        protectStatus.textContent = "Native app unavailable";
        return;
    }

    try {
        const result = await plugin.getTvProtectStatus();

        updateProtectUI(result.protected === true);

    } catch (error) {
        protectStatus.textContent = "Status unavailable";

        console.error(
            "Could not read Protect Mode status:",
            error
        );
    }
}

// ==========================================
// PROTECT MODE LISTENER
// ==========================================

async function registerProtectListener() {
    const plugin = getNativePlugin(false);

    if (!plugin || protectListener) return;

    try {
        protectListener = await plugin.addListener(
            "tvProtectChanged",
            event => {
                updateProtectUI(event.protected === true);
            }
        );

    } catch (error) {
        console.error("Protect listener:", error);
    }
}

// ==========================================
// PROTECT MODE BUTTON
// ==========================================

protectToggle.addEventListener("click", async () => {
    if (protectBusy) return;

    const plugin = getNativePlugin();

    if (!plugin) return;

    protectBusy = true;
    protectToggle.disabled = true;

    const enable = !protectEnabled;

    try {
        if (enable) {
            const result = await plugin.enableTvProtect();

            if (!result || result.protected !== true) {
                throw new Error("Protect Mode could not be enabled.");
            }

            updateProtectUI(true);

            toast("TV Protect Mode enabled.");

        } else {
            const result = await plugin.disableTvProtect();

            if (!result || result.protected !== false) {
                throw new Error("Protect Mode could not be disabled.");
            }

            updateProtectUI(false);

            toast("Protect Mode disabled. Reconnect to TV.");
        }

    } catch (error) {
        toast(error.message || "Protect Mode action failed.");

        await loadProtectStatus();

    } finally {
        protectBusy = false;
        protectToggle.disabled = false;
    }
});

// ==========================================
// NATIVE INITIALIZATION
// ==========================================

async function initializeNSYNC() {
    if (initialized) return;

    if (!requireElements()) return;

    updateSelectedTVUI();

    protectStatus.textContent = "Checking native connection...";

    for (let attempt = 0; attempt < 20; attempt++) {
        const plugin = getNativePlugin(false);

        if (plugin) {
            try {
                // This must exist in NsyncRemotePlugin.kt.
                const result = await plugin.ping();

                if (result?.native !== true) {
                    throw new Error("Native bridge not responding.");
                }

                initialized = true;

                console.log("NSYNC Native Connected:", result);

                await registerProtectListener();
                await loadProtectStatus();

                toast("NSYNC Native connected.");

                return;

            } catch (error) {
                console.error("Native connection failed:", error);
            }
        }

        await new Promise(resolve => {
            setTimeout(resolve, 250);
        });
    }

    protectStatus.textContent = "Native app unavailable";

    console.error(
        "NSYNC: Native Android plugin was not found."
    );

    toast("Native plugin unavailable. Check Android APK.");
}

// ==========================================
// PAGE EXIT
// ==========================================

window.addEventListener("pagehide", () => {
    const plugin = getNativePlugin(false);

    if (remoteConnected && plugin) {
        plugin.disconnectRemote().catch(error => {
            console.warn("Disconnect error:", error);
        });
    }
});

// ==========================================
// START APP
// ==========================================

if (document.readyState === "loading") {
    document.addEventListener(
        "DOMContentLoaded",
        initializeNSYNC,
        { once: true }
    );
} else {
    initializeNSYNC();
}
