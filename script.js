
import { Capacitor, registerPlugin } from "@capacitor/core";

// ==========================================
// NSYNC NATIVE PLUGIN
// ==========================================

const NsyncRemote = registerPlugin("NsyncRemote");

const $ = (id) => document.getElementById(id);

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
    toast: $("toast")
};

// ==========================================
// APPLICATION STATE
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
let toastTimer = null;
let discoveryTimer = null;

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

    el.toast.textContent = message;
    el.toast.classList.add("show");

    clearTimeout(toastTimer);

    toastTimer = setTimeout(() => {
        el.toast.classList.remove("show");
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
        if (el.remotePanel) el.remotePanel.hidden = true;
        if (el.pinSection) el.pinSection.hidden = true;
        if (el.disconnectBtn) el.disconnectBtn.hidden = true;
        if (el.connectBtn) el.connectBtn.hidden = false;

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

// ==========================================
// REMOTE BUTTONS
// ==========================================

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
        toast("Opening " + (options.name || SUPPORTED_APPS[app] || "TV app") + "...");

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

// Other UI code can call:
// launchCustomTVApp("My TV App", "com.example.tvapp");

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
            await plugin.disconnectRemote();
            await plugin.cancelPairing();
        }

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

    stopDiscovery();

    discoveryListener?.remove();
    discoveryErrorListener?.remove();
    protectListener?.remove();
});

// ==========================================
// OPTIONAL GLOBAL APP FUNCTION
// ==========================================

window.NSYNC = {
    launchCustomTVApp,
    launchTVApp,
    sendKey,
    disconnectTV
};
