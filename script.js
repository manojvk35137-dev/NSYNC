
import { Capacitor, registerPlugin } from "@capacitor/core";

const NsyncRemote = registerPlugin("NsyncRemote");
const $ = id => document.getElementById(id);

const el = {
    connectionDot: $("connectionDot"),
    connectionStatus: $("connectionStatus"),
    findTvBtn: $("findTvBtn"),
    stopDiscoveryBtn: $("stopDiscoveryBtn"),
    discoveryStatus: $("discoveryStatus"),
    deviceList: $("deviceList"),
    tvIp: $("tvIp"),
    manualConnectBtn: $("manualConnectBtn"),
    selectedPanel: $("selectedPanel"),
    selectedTvName: $("selectedTvName"),
    selectedTvIp: $("selectedTvIp"),
    connectBtn: $("connectBtn"),
    disconnectBtn: $("disconnectBtn"),
    pairingPanel: $("pairingPanel"),
    pairingStatus: $("pairingStatus"),
    startPairingBtn: $("startPairingBtn"),
    pinSection: $("pinSection"),
    pairingPin: $("pairingPin"),
    finishPairingBtn: $("finishPairingBtn"),
    cancelPairingBtn: $("cancelPairingBtn"),
    protectStatus: $("protectStatus"),
    protectDescription: $("protectDescription"),
    protectToggle: $("protectToggle"),
    remotePanel: $("remotePanel"),
    remoteStatus: $("remoteStatus"),
    toast: $("toast"),

    openMouseMode: $("openMouseMode"),
    mousePanel: $("mousePanel"),
    closeMouseMode: $("closeMouseMode"),
    mouseTouchpad: $("mouseTouchpad"),
    mousePointer: $("mousePointer"),
    mouseLeftClick: $("mouseLeftClick"),
    mouseRightClick: $("mouseRightClick"),
    mouseScrollUp: $("mouseScrollUp"),
    mouseScrollDown: $("mouseScrollDown"),
    mouseStatus: $("mouseStatus"),
    mouseStatusDot: $("mouseStatusDot"),
    mouseConnectBtn: $("mouseConnectBtn"),
    mouseNote: $("mouseNote")
};

// ==========================================
// STATE
// ==========================================

let selectedTV = null;
let discoveredTVs = new Map();

let discoveryRunning = false;
let pairingStarted = false;
let paired = false;
let remoteConnected = false;

let protectEnabled = false;
let busy = false;
let disconnecting = false;
let nativeReady = false;

let discoveryListener = null;
let discoveryErrorListener = null;
let protectListener = null;
let mouseConnectionListener = null;
let mouseRegistrationListener = null;

let toastTimer = null;
let discoveryTimer = null;

let mouseReady = false;
let mouseConnected = false;
let mouseStarting = false;
let mouseConnectionPending = false;
let mouseConnectionTimer = null;
let mouseButtons = 0;

let mousePointerX = 50;
let mousePointerY = 50;
let mouseLastX = 0;
let mouseLastY = 0;
let mousePointerActive = false;

let mouseMoveQueue = Promise.resolve();

// ==========================================
// PLATFORM
// ==========================================

const isAndroidApp = Capacitor.isNativePlatform();

function getNativePlugin(showMessage = true) {
    if (!isAndroidApp) {
        if (showMessage) {
            toast("Open the installed NSYNC Android APK.");
        }
        return null;
    }

    if (!nativeReady && showMessage) {
        toast("NSYNC native plugin is not ready.");
    }

    return nativeReady ? NsyncRemote : null;
}

// ==========================================
// TOAST
// ==========================================

function toast(message) {
    if (!el.toast) {
        console.log("NSYNC:", message);
        return;
    }

    clearTimeout(toastTimer);

    el.toast.textContent = String(message);
    el.toast.hidden = false;
    el.toast.classList.add("show");

    toastTimer = setTimeout(() => {
        el.toast.classList.remove("show");
        el.toast.hidden = true;
    }, 2800);
}

// ==========================================
// STATUS
// ==========================================

function setConnectionStatus(message, connected = false) {
    if (el.connectionStatus) {
        el.connectionStatus.textContent = message;
    }

    el.connectionDot?.classList.toggle("connected", connected);

    if (el.remoteStatus) {
        el.remoteStatus.textContent = message;
    }
}

function setPairingStatus(message) {
    if (el.pairingStatus) {
        el.pairingStatus.textContent = message;
    }
}

function clearMouseConnectionPending() {
    mouseConnectionPending = false;

    if (mouseConnectionTimer) {
        clearTimeout(mouseConnectionTimer);
        mouseConnectionTimer = null;
    }
}

function updateMouseStatus(message, connected = false) {
    if (el.mouseStatus) {
        el.mouseStatus.textContent = message;
    }

    el.mouseStatusDot?.classList.toggle("connected", connected);

    if (el.mouseConnectBtn) {
        el.mouseConnectBtn.disabled =
            protectEnabled ||
            mouseStarting ||
            mouseConnectionPending ||
            connected;
    }

    if (el.mouseNote) {
        el.mouseNote.textContent = message;
    }
}

function refreshMouseStatus() {
    if (protectEnabled) {
        updateMouseStatus("Blocked by Protect Mode");
        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Connect Mouse";
        }
        return;
    }

    if (mouseConnected) {
        updateMouseStatus("Connected to TV — mouse is ready", true);

        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Connected";
            el.mouseConnectBtn.disabled = true;
        }
        return;
    }

    if (mouseConnectionPending) {
        updateMouseStatus("Connecting to TV…");

        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Connecting…";
            el.mouseConnectBtn.disabled = true;
        }
        return;
    }

    if (mouseStarting) {
        updateMouseStatus("Starting Bluetooth mouse…");

        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Starting…";
            el.mouseConnectBtn.disabled = true;
        }
        return;
    }

    if (mouseReady) {
        updateMouseStatus("Mouse ready — select your TV");

        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Connect TV";
            el.mouseConnectBtn.disabled = false;
        }
        return;
    }

    updateMouseStatus("Not connected");

    if (el.mouseConnectBtn) {
        el.mouseConnectBtn.textContent = "Connect Mouse";
        el.mouseConnectBtn.disabled = false;
    }
}

// ==========================================
// IP VALIDATION
// ==========================================

function validIP(ip) {
    if (!ip) return false;

    const parts = ip.trim().split(".");
    if (parts.length !== 4) return false;

    return parts.every(part => {
        if (!/^\d+$/.test(part)) return false;
        const number = Number(part);
        return number >= 0 && number <= 255;
    });
}

// ==========================================
// RESET REMOTE UI
// ==========================================

function resetRemoteUI(status = "DISCONNECTED") {
    remoteConnected = false;
    paired = false;
    pairingStarted = false;

    if (el.remotePanel) el.remotePanel.hidden = true;
    if (el.disconnectBtn) el.disconnectBtn.hidden = true;
    if (el.connectBtn) el.connectBtn.hidden = false;
    if (el.pinSection) el.pinSection.hidden = true;
    if (el.pairingPanel) el.pairingPanel.hidden = true;
    if (el.pairingPin) el.pairingPin.value = "";

    closeMousePanel();
    setConnectionStatus(status, false);
}

// ==========================================
// PROTECT MODE UI
// ==========================================

function updateProtectUI() {
    if (el.protectToggle) {
        el.protectToggle.checked = protectEnabled;
    }

    if (el.protectStatus) {
        el.protectStatus.textContent =
            protectEnabled ? "PROTECT MODE ON" : "PROTECT MODE OFF";
    }

    if (el.protectDescription) {
        el.protectDescription.textContent = protectEnabled
            ? "Remote commands are blocked until Protect Mode is disabled."
            : "Remote commands are allowed when connected to a paired TV.";
    }

    if (el.findTvBtn) {
        el.findTvBtn.disabled =
            protectEnabled || discoveryRunning || busy;
    }

    if (el.connectBtn) {
        el.connectBtn.disabled =
            protectEnabled || !selectedTV || busy || disconnecting;
    }

    if (el.startPairingBtn) {
        el.startPairingBtn.disabled =
            protectEnabled || !selectedTV || busy || disconnecting;
    }

    if (el.finishPairingBtn) {
        el.finishPairingBtn.disabled =
            protectEnabled || busy || disconnecting;
    }

    if (el.disconnectBtn) {
        el.disconnectBtn.disabled = disconnecting;
    }

    if (protectEnabled) {
        closeMousePanel();

        if (el.remotePanel) el.remotePanel.hidden = true;
        if (el.pinSection) el.pinSection.hidden = true;
        if (el.disconnectBtn) el.disconnectBtn.hidden = true;
        if (el.connectBtn) el.connectBtn.hidden = false;

        clearMouseConnectionPending();

        mouseReady = false;
        mouseConnected = false;
        mouseButtons = 0;

        setConnectionStatus("PROTECTED", false);
        setPairingStatus("Protect Mode is active.");
    } else {
        if (el.disconnectBtn) {
            el.disconnectBtn.hidden = !remoteConnected;
        }

        if (el.connectBtn) {
            el.connectBtn.hidden = remoteConnected;
        }
    }

    refreshMouseStatus();
}

// ==========================================
// PROTECT STATUS
// ==========================================

async function loadProtectStatus() {
    const plugin = getNativePlugin(false);
    if (!plugin) return;

    try {
        const result = await plugin.getTvProtectStatus();
        protectEnabled = result.protected === true;
        updateProtectUI();
    } catch (error) {
        console.error("Protect status error:", error);
    }
}

// ==========================================
// SET PROTECT MODE
// ==========================================

async function setProtectMode(enabled) {
    const plugin = getNativePlugin();

    if (!plugin || busy || disconnecting) {
        updateProtectUI();
        return;
    }

    busy = true;
    updateProtectUI();

    try {
        if (enabled) {
            await plugin.enableTvProtect();

            protectEnabled = true;
            clearMouseConnectionPending();

            mouseReady = false;
            mouseConnected = false;
            mouseButtons = 0;

            await stopDiscovery();
            resetRemoteUI("PROTECTED");

            toast("Protect Mode enabled.");
        } else {
            await plugin.disableTvProtect();

            protectEnabled = false;

            setConnectionStatus(
                selectedTV ? "TV SELECTED" : "READY TO CONNECT",
                false
            );

            setPairingStatus("Protect Mode disabled.");
            toast("Protect Mode disabled.");
        }
    } catch (error) {
        console.error("Protect Mode error:", error);

        try {
            const result = await plugin.getTvProtectStatus();
            protectEnabled = result.protected === true;
        } catch (_) {}

        toast(error.message || "Could not change Protect Mode.");
    } finally {
        busy = false;
        updateProtectUI();
        updateSelectedTV();
    }
}

el.protectToggle?.addEventListener("change", event => {
    setProtectMode(event.target.checked);
});

// ==========================================
// SELECTED TV
// ==========================================

function updateSelectedTV() {
    if (!selectedTV) {
        if (el.selectedPanel) el.selectedPanel.hidden = true;
        if (el.connectBtn) el.connectBtn.disabled = true;
        return;
    }

    if (el.selectedPanel) el.selectedPanel.hidden = false;

    if (el.selectedTvName) {
        el.selectedTvName.textContent = selectedTV.name;
    }

    if (el.selectedTvIp) {
        el.selectedTvIp.textContent = selectedTV.host;
    }

    if (el.connectBtn) {
        el.connectBtn.disabled =
            protectEnabled || busy || disconnecting;
        el.connectBtn.hidden = remoteConnected;
    }

    if (el.startPairingBtn) {
        el.startPairingBtn.disabled =
            protectEnabled || busy || disconnecting;
    }
}

// ==========================================
// SELECT TV
// ==========================================

async function selectTV(tv) {
    if (protectEnabled) {
        toast("Disable Protect Mode first.");
        return;
    }

    if (busy || disconnecting) return;

    if (!tv || !validIP(tv.host)) {
        toast("Invalid TV IP address.");
        return;
    }

    const plugin = getNativePlugin();
    if (!plugin) return;

    try {
        await plugin.selectTv({ host: tv.host });

        selectedTV = {
            name: tv.name || "Android TV",
            host: tv.host,
            port: tv.port || 6466
        };

        resetRemoteUI("TV SELECTED");
        updateSelectedTV();

        document.querySelectorAll(".device-item").forEach(item => {
            item.classList.toggle(
                "selected",
                item.dataset.host === selectedTV.host
            );
        });

        toast("Selected " + selectedTV.name);
    } catch (error) {
        toast(error.message || "Could not select TV.");
    }
}

// ==========================================
// RENDER TV
// ==========================================

function renderTV(tv) {
    if (!tv || !validIP(tv.host)) return;
    if (discoveredTVs.has(tv.host)) return;

    discoveredTVs.set(tv.host, tv);

    if (!el.deviceList) return;

    const item = document.createElement("div");
    item.className = "device-item";
    item.dataset.host = tv.host;

    const details = document.createElement("div");
    details.className = "device-details";

    const name = document.createElement("strong");
    name.textContent = tv.name || "Android TV";

    const ip = document.createElement("small");
    ip.textContent = tv.host;

    details.append(name, ip);

    const button = document.createElement("button");
    button.type = "button";
    button.textContent = "Select";
    button.addEventListener("click", () => selectTV(tv));

    item.append(details, button);
    el.deviceList.appendChild(item);

    if (el.discoveryStatus) {
        el.discoveryStatus.textContent =
            `${discoveredTVs.size} compatible TV(s) found.`;
    }
}

// ==========================================
// LISTENER CLEANUP
// ==========================================

async function removeDiscoveryListeners() {
    try {
        await discoveryListener?.remove();
    } catch (_) {}

    try {
        await discoveryErrorListener?.remove();
    } catch (_) {}

    discoveryListener = null;
    discoveryErrorListener = null;
}

// ==========================================
// STOP DISCOVERY
// ==========================================

async function stopDiscovery() {
    const plugin = getNativePlugin(false);

    discoveryRunning = false;

    if (discoveryTimer) {
        clearTimeout(discoveryTimer);
        discoveryTimer = null;
    }

    try {
        await plugin?.stopDiscovery();
    } catch (error) {
        console.warn("Stop discovery:", error);
    }

    if (el.findTvBtn) {
        el.findTvBtn.disabled = protectEnabled || busy;
        el.findTvBtn.textContent = "Find TV";
    }

    if (el.stopDiscoveryBtn) {
        el.stopDiscoveryBtn.disabled = true;
    }
}

el.stopDiscoveryBtn?.addEventListener("click", stopDiscovery);

// ==========================================
// FIND TV
// ==========================================

async function findTVs() {
    const plugin = getNativePlugin();

    if (!plugin || discoveryRunning || busy || disconnecting) return;

    if (protectEnabled) {
        toast("Disable Protect Mode first.");
        return;
    }

    await stopDiscovery();
    await removeDiscoveryListeners();

    discoveredTVs.clear();

    if (el.deviceList) {
        el.deviceList.replaceChildren();

        const empty = document.createElement("p");
        empty.className = "empty-state";
        empty.textContent = "Searching for Android TVs...";

        el.deviceList.appendChild(empty);
    }

    discoveryRunning = true;

    if (el.findTvBtn) {
        el.findTvBtn.disabled = true;
        el.findTvBtn.textContent = "Scanning...";
    }

    if (el.stopDiscoveryBtn) {
        el.stopDiscoveryBtn.disabled = false;
    }

    if (el.discoveryStatus) {
        el.discoveryStatus.textContent =
            "Searching your Wi-Fi network...";
    }

    try {
        discoveryListener = await plugin.addListener(
            "tvFound",
            tv => {
                if (!discoveryRunning || protectEnabled) return;

                if (el.deviceList?.querySelector(".empty-state")) {
                    el.deviceList.replaceChildren();
                }

                renderTV(tv);
            }
        );

        discoveryErrorListener = await plugin.addListener(
            "discoveryError",
            event => {
                if (el.discoveryStatus) {
                    el.discoveryStatus.textContent =
                        event.message || "Discovery error.";
                }
                stopDiscovery();
            }
        );

        await plugin.startDiscovery();

        discoveryTimer = setTimeout(async () => {
            if (!discoveryRunning) return;

            await stopDiscovery();

            if (el.discoveryStatus) {
                el.discoveryStatus.textContent =
                    discoveredTVs.size
                        ? `${discoveredTVs.size} TV(s) found. Select a TV.`
                        : "No compatible TV found. Check Wi-Fi and try again.";
            }

            if (discoveredTVs.size === 0 && el.deviceList) {
                el.deviceList.replaceChildren();

                const empty = document.createElement("p");
                empty.className = "empty-state";
                empty.textContent = "No compatible TV found.";

                el.deviceList.appendChild(empty);
            }
        }, 15000);

    } catch (error) {
        await stopDiscovery();
        toast(error.message || "TV discovery failed.");

        if (el.discoveryStatus) {
            el.discoveryStatus.textContent =
                error.message || "Could not find TVs.";
        }
    }
}

el.findTvBtn?.addEventListener("click", findTVs);

// ==========================================
// MANUAL IP
// ==========================================

el.manualConnectBtn?.addEventListener("click", async () => {
    const host = el.tvIp?.value.trim();

    if (!validIP(host)) {
        toast("Enter a valid TV IP address.");
        return;
    }

    await selectTV({
        name: "Manual TV",
        host,
        port: 6466
    });
});

// ==========================================
// START PAIRING
// ==========================================

el.connectBtn?.addEventListener("click", startPairing);
el.startPairingBtn?.addEventListener("click", startPairing);

async function startPairing() {
    const plugin = getNativePlugin();

    if (!plugin || busy || disconnecting) return;

    if (protectEnabled) {
        toast("Disable Protect Mode first.");
        return;
    }

    if (!selectedTV) {
        toast("Find and select a TV first.");
        return;
    }

    busy = true;
    updateSelectedTV();
    updateProtectUI();

    try {
        await stopDiscovery();

        setConnectionStatus("CONNECTING", false);
        setPairingStatus("Sending pairing request...");

        const result = await plugin.startPairing({
            host: selectedTV.host
        });

        if (result.state !== "awaiting_pin") {
            throw new Error(
                result.message || "Pairing could not start."
            );
        }

        pairingStarted = true;

        if (el.pairingPanel) el.pairingPanel.hidden = false;
        if (el.pinSection) el.pinSection.hidden = false;

        setPairingStatus("Enter the PIN shown on your TV.");
        setConnectionStatus("WAITING FOR PIN", false);

        toast("Pairing request sent.");
    } catch (error) {
        setPairingStatus(error.message || "Pairing failed.");
        setConnectionStatus("NOT CONNECTED", false);
        toast(error.message || "Could not start pairing.");
    } finally {
        busy = false;
        updateSelectedTV();
        updateProtectUI();
    }
}

// ==========================================
// PIN INPUT
// ==========================================

el.pairingPin?.addEventListener("input", () => {
    el.pairingPin.value = el.pairingPin.value
        .toUpperCase()
        .replace(/[^0-9A-F]/g, "")
        .slice(0, 6);
});

// ==========================================
// FINISH PAIRING
// ==========================================

el.finishPairingBtn?.addEventListener("click", finishPairing);

async function finishPairing() {
    const plugin = getNativePlugin();

    if (!plugin || busy || disconnecting) return;

    if (protectEnabled) {
        toast("Protect Mode is ON.");
        return;
    }

    if (!pairingStarted || !selectedTV) {
        toast("Start pairing first.");
        return;
    }

    const pin = el.pairingPin?.value.trim() || "";

    if (!/^[0-9A-F]{6}$/.test(pin)) {
        toast("Enter the 6-character PIN.");
        return;
    }

    busy = true;
    updateProtectUI();

    try {
        setPairingStatus("Verifying PIN...");

        const result = await plugin.finishPairing({ pin });

        if (result.state !== "paired") {
            throw new Error(
                result.message || "PIN verification failed."
            );
        }

        pairingStarted = false;
        paired = true;

        if (el.pinSection) el.pinSection.hidden = true;
        if (el.pairingPin) el.pairingPin.value = "";

        setPairingStatus("Pairing successful. Connecting remote...");
        toast("TV paired successfully.");

        await connectRemote();

    } catch (error) {
        setPairingStatus(error.message || "Pairing failed.");
        setConnectionStatus("PAIRING FAILED", false);
        toast(error.message || "Could not verify PIN.");
    } finally {
        busy = false;
        updateSelectedTV();
        updateProtectUI();
    }
}

// ==========================================
// CONNECT REMOTE SESSION
// ==========================================

async function connectRemote() {
    const plugin = getNativePlugin();

    if (!plugin || !selectedTV) {
        throw new Error("Native plugin unavailable.");
    }

    if (protectEnabled) {
        throw new Error("Protect Mode is ON.");
    }

    const result = await plugin.connectRemote({
        host: selectedTV.host
    });

    if (!result || result.connected !== true) {
        throw new Error("Remote connection was not confirmed.");
    }

    if (protectEnabled) {
        await plugin.disconnectRemote();
        throw new Error("Protect Mode is ON.");
    }

    remoteConnected = true;
    paired = true;

    if (el.remotePanel) el.remotePanel.hidden = false;
    if (el.disconnectBtn) el.disconnectBtn.hidden = false;
    if (el.connectBtn) el.connectBtn.hidden = true;
    if (el.pairingPanel) el.pairingPanel.hidden = true;

    setConnectionStatus("CONNECTED", true);
    setPairingStatus("Connected to " + selectedTV.name);

    toast("NSYNC connected to " + selectedTV.name);
}

// ==========================================
// CANCEL PAIRING
// ==========================================

el.cancelPairingBtn?.addEventListener("click", async () => {
    const plugin = getNativePlugin();

    if (!plugin || busy || disconnecting) return;

    try {
        await plugin.cancelPairing();

        pairingStarted = false;
        paired = false;
        remoteConnected = false;

        if (el.pinSection) el.pinSection.hidden = true;
        if (el.pairingPanel) el.pairingPanel.hidden = true;
        if (el.pairingPin) el.pairingPin.value = "";

        setPairingStatus("Pairing cancelled.");
        setConnectionStatus("NOT CONNECTED", false);

        toast("Pairing cancelled.");
    } catch (error) {
        toast(error.message || "Could not cancel pairing.");
    }
});

// ==========================================
// REMOTE KEY MAP
// ==========================================

const KEY_CODES = {
    POWER: 26,
    HOME: 3,
    BACK: 4,
    UP: 19,
    DOWN: 20,
    LEFT: 21,
    RIGHT: 22,
    CENTER: 23,
    VOLUME_UP: 24,
    VOLUME_DOWN: 25,
    MUTE: 164,
    REWIND: 89,
    PLAY_PAUSE: 85,
    FAST_FORWARD: 90
};

// ==========================================
// SEND KEY
// ==========================================

async function sendKey(key) {
    if (protectEnabled) {
        toast("Protect Mode is ON. Commands blocked.");
        return;
    }

    if (!remoteConnected || !paired || !selectedTV) {
        toast("Connect to your TV first.");
        return;
    }

    const plugin = getNativePlugin();
    if (!plugin) return;

    const keyCode = KEY_CODES[key];

    if (!keyCode) {
        toast("Unsupported remote key.");
        return;
    }

    try {
        await plugin.sendKey({ keyCode });
    } catch (error) {
        console.error("Remote key error:", error);
        resetRemoteUI("DISCONNECTED");
        toast(error.message || "Remote command failed.");
    }
}

document.querySelectorAll("[data-key]").forEach(button => {
    button.addEventListener("click", () => {
        sendKey(button.dataset.key);
    });
});

// ==========================================
// APP LAUNCH
// ==========================================

const SUPPORTED_APPS = {
    youtube: "YouTube",
    netflix: "Netflix",
    hotstar: "Hotstar",
    vlc: "VLC"
};

async function launchTVApp(options = {}) {
    if (protectEnabled) {
        toast("Protect Mode is ON.");
        return;
    }

    if (!remoteConnected || !paired) {
        toast("Connect to your TV first.");
        return;
    }

    const plugin = getNativePlugin();
    if (!plugin) return;

    const packageId = options.packageId?.trim();
    const app = options.app?.toLowerCase();

    if (!packageId && !SUPPORTED_APPS[app]) {
        toast("Invalid TV app.");
        return;
    }

    try {
        toast(
            "Opening " +
            (options.name || SUPPORTED_APPS[app] || "TV app") +
            "..."
        );

        const result = packageId
            ? await plugin.launchApp({ packageId })
            : await plugin.launchApp({ app });

        if (result?.success) {
            toast("TV app launch request sent.");
        }
    } catch (error) {
        toast(error.message || "Could not launch TV app.");
    }
}

document.querySelectorAll("[data-app]").forEach(button => {
    button.addEventListener("click", () => {
        launchTVApp({
            app: button.dataset.app,
            name: SUPPORTED_APPS[button.dataset.app]
        });
    });
});

// ==========================================
// CUSTOM APP LAUNCH
// ==========================================

async function launchCustomTVApp(name, packageId) {
    if (!name || !packageId) {
        toast("App name and Package ID are required.");
        return;
    }

    await launchTVApp({
        name,
        packageId
    });
}

// ==========================================
// BLUETOOTH MOUSE LISTENERS
// ==========================================

async function registerMouseListeners() {
    const plugin = getNativePlugin(false);
    if (!plugin) return;

    try {
        await mouseConnectionListener?.remove();
    } catch (_) {}

    try {
        await mouseRegistrationListener?.remove();
    } catch (_) {}

    mouseConnectionListener = null;
    mouseRegistrationListener = null;

    try {
        mouseConnectionListener = await plugin.addListener(
            "mouseConnectionChanged",
            event => {
                mouseConnected = event.connected === true;

                if (mouseConnected) {
                    clearMouseConnectionPending();
                    refreshMouseStatus();
                    toast("Bluetooth mouse connected.");
                } else {
                    mouseButtons = 0;
                    mousePointerActive = false;

                    // A false event while connecting does not prove
                    // that the new connection attempt has failed.
                    refreshMouseStatus();

                    if (!protectEnabled && !mouseConnectionPending) {
                        toast("Bluetooth mouse disconnected.");
                    }
                }
            }
        );

        mouseRegistrationListener = await plugin.addListener(
            "mouseRegistrationChanged",
            event => {
                mouseReady = event.registered === true;
                refreshMouseStatus();
            }
        );
    } catch (error) {
        console.warn("Mouse listeners:", error);
    }
}

// ==========================================
// OPEN MOUSE PANEL
// ==========================================

function openMousePanel() {
    if (protectEnabled) {
        toast("Protect Mode is ON.");
        return;
    }

    if (!remoteConnected) {
        toast("Connect to your TV first.");
        return;
    }

    if (el.mousePanel) {
        el.mousePanel.hidden = false;
    }

    refreshMouseStatus();
}

function closeMousePanel() {
    if (el.mousePanel) {
        el.mousePanel.hidden = true;
    }

    mousePointerActive = false;
    mouseButtons = 0;
}

el.openMouseMode?.addEventListener("click", openMousePanel);
el.closeMouseMode?.addEventListener("click", closeMousePanel);

// ==========================================
// START BLUETOOTH MOUSE
// ==========================================

async function startBluetoothMouse() {
    const plugin = getNativePlugin();

    if (!plugin || protectEnabled || mouseStarting) return;

    if (mouseConnected) {
        toast("Mouse is already connected.");
        return;
    }

    mouseStarting = true;
    refreshMouseStatus();

    try {
        const permission = await plugin.requestMousePermission();

        if (!permission?.granted) {
            throw new Error("Bluetooth permission is required.");
        }

        updateMouseStatus("Starting Bluetooth mouse...");

        const result = await plugin.startMouse();

        if (result?.registered !== true && !mouseReady) {
            throw new Error("Bluetooth mouse registration was not confirmed.");
        }

        mouseReady = true;
        refreshMouseStatus();

        await chooseBluetoothTV();

    } catch (error) {
        clearMouseConnectionPending();

        mouseReady = false;
        mouseConnected = false;

        console.error("Mouse start error:", error);
        updateMouseStatus(error.message || "Could not start Bluetooth mouse.");
        toast(error.message || "Could not start Bluetooth mouse.");
    } finally {
        mouseStarting = false;
        refreshMouseStatus();
    }
}

el.mouseConnectBtn?.addEventListener("click", startBluetoothMouse);

// ==========================================
// CHOOSE PAIRED TV
// ==========================================

async function chooseBluetoothTV() {
    const plugin = getNativePlugin(false);
    if (!plugin || protectEnabled) return;

    try {
        const result = await plugin.getMouseDevices();
        const devices = result?.devices || [];

        if (!devices.length) {
            updateMouseStatus(
                "No paired TV found. Pair NSYNC Mouse in TV Bluetooth settings."
            );

            toast(
                "Pair NSYNC Mouse with your TV first, then try again."
            );
            return;
        }

        const options = devices.map((device, index) =>
            `${index + 1}. ${device.name} (${device.address})`
        ).join("\n");

        const answer = window.prompt(
            "Choose your paired TV by number:\n\n" + options
        );

        if (answer === null) {
            refreshMouseStatus();
            return;
        }

        const index = Number(answer) - 1;

        if (
            !Number.isInteger(index) ||
            index < 0 ||
            index >= devices.length
        ) {
            toast("Invalid device selection.");
            refreshMouseStatus();
            return;
        }

        const device = devices[index];

        // Set pending BEFORE connectMouse because the native event
        // may arrive while connectMouse() is still awaiting.
        clearMouseConnectionPending();
        mouseConnectionPending = true;
        refreshMouseStatus();

        await plugin.connectMouse({
            address: device.address
        });

        // The native event may already have confirmed connection.
        if (mouseConnected) {
            clearMouseConnectionPending();
            refreshMouseStatus();
            return;
        }

        updateMouseStatus("Connecting to " + device.name + "…");

        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Connecting…";
            el.mouseConnectBtn.disabled = true;
        }

        toast("Waiting for " + device.name + " to connect.");

        mouseConnectionTimer = setTimeout(() => {
            mouseConnectionTimer = null;

            if (!mouseConnected && mouseConnectionPending) {
                mouseConnectionPending = false;

                updateMouseStatus(
                    "Connection not confirmed. Check TV pairing and Bluetooth support."
                );

                if (el.mouseConnectBtn) {
                    el.mouseConnectBtn.textContent = "Retry Connect";
                    el.mouseConnectBtn.disabled = false;
                }

                toast("Mouse connection was not confirmed. Try again.");
            }
        }, 15000);

    } catch (error) {
        clearMouseConnectionPending();

        const message =
            error?.message || "Mouse connection failed.";

        updateMouseStatus("Connection failed: " + message);

        if (el.mouseConnectBtn) {
            el.mouseConnectBtn.textContent = "Retry Connect";
            el.mouseConnectBtn.disabled = protectEnabled || mouseStarting;
        }

        toast(message);
    }
}

// ==========================================
// SERIAL MOUSE REPORT QUEUE
// ==========================================

function queueMouseReport(report) {
    mouseMoveQueue = mouseMoveQueue
        .catch(() => {})
        .then(async () => {
            if (protectEnabled || !mouseReady || !mouseConnected) {
                return;
            }

            const plugin = getNativePlugin(false);
            if (!plugin) return;

            await plugin.sendMouseReport({
                buttons: Math.max(0, Math.min(7, report.buttons ?? 0)),
                dx: Math.max(-127, Math.min(127, Math.round(report.dx ?? 0))),
                dy: Math.max(-127, Math.min(127, Math.round(report.dy ?? 0))),
                wheel: Math.max(-127, Math.min(127, Math.round(report.wheel ?? 0)))
            });
        })
        .catch(error => {
            console.warn("Mouse report failed:", error);
            updateMouseStatus("Mouse report failed");
        });

    return mouseMoveQueue;
}

async function sendMouseReport({
    buttons = 0,
    dx = 0,
    dy = 0,
    wheel = 0
} = {}) {
    return queueMouseReport({ buttons, dx, dy, wheel });
}

// ==========================================
// MOVEMENT CHUNKING
// ==========================================

async function sendMouseMovement(dx, dy) {
    if (protectEnabled || !mouseConnected || !mouseReady) return;

    let remainingX = Math.round(dx);
    let remainingY = Math.round(dy);

    while (remainingX !== 0 || remainingY !== 0) {
        const partX = Math.max(-127, Math.min(127, remainingX));
        const partY = Math.max(-127, Math.min(127, remainingY));

        remainingX -= partX;
        remainingY -= partY;

        queueMouseReport({
            buttons: mouseButtons,
            dx: partX,
            dy: partY
        });
    }

    return mouseMoveQueue;
}

// ==========================================
// TOUCHPAD POINTER PREVIEW
// ==========================================

function updateMousePointer() {
    if (!el.mousePointer) return;

    el.mousePointer.style.left = mousePointerX + "%";
    el.mousePointer.style.top = mousePointerY + "%";
}

function handleTouchpadStart(event) {
    if (protectEnabled) return;

    mousePointerActive = true;

    const point = event.touches?.[0] || event;

    mouseLastX = point.clientX;
    mouseLastY = point.clientY;

    try {
        el.mouseTouchpad?.setPointerCapture?.(event.pointerId);
    } catch (_) {}

    event.preventDefault?.();
}

function handleTouchpadMove(event) {
    if (!mousePointerActive || protectEnabled) return;

    const point = event.touches?.[0] || event;

    const dx = point.clientX - mouseLastX;
    const dy = point.clientY - mouseLastY;

    mouseLastX = point.clientX;
    mouseLastY = point.clientY;

    if (!el.mouseTouchpad) return;

    const rect = el.mouseTouchpad.getBoundingClientRect();

    if (!rect.width || !rect.height) return;

    mousePointerX = Math.max(
        0,
        Math.min(100, mousePointerX + (dx / rect.width) * 100)
    );

    mousePointerY = Math.max(
        0,
        Math.min(100, mousePointerY + (dy / rect.height) * 100)
    );

    updateMousePointer();

    sendMouseMovement(dx * 1.5, dy * 1.5);

    event.preventDefault?.();
}

function handleTouchpadEnd(event) {
    mousePointerActive = false;
    event.preventDefault?.();
}

if (el.mouseTouchpad) {
    el.mouseTouchpad.addEventListener(
        "pointerdown",
        handleTouchpadStart
    );

    el.mouseTouchpad.addEventListener(
        "pointermove",
        handleTouchpadMove
    );

    el.mouseTouchpad.addEventListener(
        "pointerup",
        handleTouchpadEnd
    );

    el.mouseTouchpad.addEventListener(
        "pointercancel",
        handleTouchpadEnd
    );

    el.mouseTouchpad.style.touchAction = "none";
}

// ==========================================
// MOUSE CLICK
// ==========================================

async function mouseClick(button) {
    if (protectEnabled) {
        toast("Protect Mode is ON.");
        return;
    }

    if (!mouseConnected || !mouseReady) {
        toast("Connect Bluetooth mouse first.");
        return;
    }

    mouseButtons = button;

    await queueMouseReport({
        buttons: mouseButtons
    });

    mouseButtons = 0;

    await queueMouseReport({
        buttons: 0
    });
}

el.mouseLeftClick?.addEventListener("click", () => {
    mouseClick(1);
});

el.mouseRightClick?.addEventListener("click", () => {
    mouseClick(2);
});

// ==========================================
// MOUSE SCROLL
// ==========================================

async function mouseScroll(amount) {
    if (protectEnabled || !mouseConnected || !mouseReady) {
        toast("Connect Bluetooth mouse first.");
        return;
    }

    await queueMouseReport({
        buttons: mouseButtons,
        wheel: amount
    });

    await queueMouseReport({
        buttons: mouseButtons,
        wheel: 0
    });
}

el.mouseScrollUp?.addEventListener("click", () => {
    mouseScroll(3);
});

el.mouseScrollDown?.addEventListener("click", () => {
    mouseScroll(-3);
});

// ==========================================
// DISCONNECT
// ==========================================

el.disconnectBtn?.addEventListener("click", disconnectTV);

async function disconnectTV() {
    const plugin = getNativePlugin(false);

    if (disconnecting) return;

    disconnecting = true;
    updateProtectUI();

    if (el.disconnectBtn) {
        el.disconnectBtn.disabled = true;
        el.disconnectBtn.textContent = "Disconnecting...";
    }

    try {
        if (plugin) {
            try {
                await plugin.stopMouse();
            } catch (_) {}

            await plugin.disconnectRemote();
            await plugin.cancelPairing();
        }

        clearMouseConnectionPending();

        mouseReady = false;
        mouseConnected = false;
        mouseButtons = 0;

        resetRemoteUI("DISCONNECTED");
        setPairingStatus("Disconnected from TV.");

        toast("TV disconnected.");
    } catch (error) {
        console.error("Disconnect error:", error);
        toast(error.message || "Disconnect request failed.");
    } finally {
        disconnecting = false;

        if (el.disconnectBtn) {
            el.disconnectBtn.textContent = "Disconnect";
            el.disconnectBtn.disabled = false;
        }

        refreshMouseStatus();
        updateSelectedTV();
        updateProtectUI();
    }
}

// ==========================================
// PROTECT MODE LISTENER
// ==========================================

async function registerProtectListener() {
    const plugin = getNativePlugin(false);
    if (!plugin) return;

    try {
        protectListener = await plugin.addListener(
            "tvProtectChanged",
            async event => {
                protectEnabled = event.protected === true;

                if (protectEnabled) {
                    await stopDiscovery();

                    clearMouseConnectionPending();

                    mouseReady = false;
                    mouseConnected = false;
                    mouseButtons = 0;

                    resetRemoteUI("PROTECTED");
                    toast("Protect Mode enabled.");
                } else {
                    setConnectionStatus(
                        selectedTV ? "TV SELECTED" : "READY TO CONNECT",
                        false
                    );
                }

                updateProtectUI();
                updateSelectedTV();
            }
        );
    } catch (error) {
        console.warn("Protect listener:", error);
    }
}

// ==========================================
// NATIVE INITIALIZATION
// ==========================================

async function initializeNSYNC() {
    if (!isAndroidApp) {
        setConnectionStatus("ANDROID APP REQUIRED", false);
        toast("Install and open the NSYNC Android APK.");
        return;
    }

    nativeReady = false;
    setConnectionStatus("CHECKING NATIVE PLUGIN", false);

    try {
        const result = await NsyncRemote.ping();

        if (!result || result.native !== true) {
            throw new Error("Native plugin unavailable.");
        }

        nativeReady = true;

        console.log("NSYNC native plugin:", result);

        setConnectionStatus("READY TO CONNECT", false);

        await loadProtectStatus();
        await registerProtectListener();
        await registerMouseListeners();

        if (el.discoveryStatus) {
            el.discoveryStatus.textContent =
                "Tap Find TV to search your Wi-Fi network.";
        }

        if (el.deviceList) {
            el.deviceList.replaceChildren();

            const empty = document.createElement("p");
            empty.className = "empty-state";
            empty.textContent = "No TV selected.";

            el.deviceList.appendChild(empty);
        }

        updateSelectedTV();
        updateProtectUI();
        updateMousePointer();
        refreshMouseStatus();

        console.log("NSYNC Native Remote Ready.");

    } catch (error) {
        nativeReady = false;

        setConnectionStatus("NATIVE APP UNAVAILABLE", false);

        toast(
            error.message ||
            "Native plugin unavailable. Rebuild and install APK."
        );

        console.error("NSYNC initialization failed:", error);
    }
}

// ==========================================
// APP START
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

// ==========================================
// CLEANUP
// ==========================================

window.addEventListener("beforeunload", () => {
    if (discoveryTimer) clearTimeout(discoveryTimer);

    clearMouseConnectionPending();

    stopDiscovery();

    discoveryListener?.remove();
    discoveryErrorListener?.remove();
    protectListener?.remove();
    mouseConnectionListener?.remove();
    mouseRegistrationListener?.remove();
});

// ==========================================
// GLOBAL APP FUNCTIONS
// ==========================================

window.NSYNC = {
    launchCustomTVApp,
    launchTVApp,
    sendKey,
    disconnectTV,
    openMousePanel,
    closeMousePanel,
    startBluetoothMouse,
    chooseBluetoothTV,
    sendMouseReport
};
