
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

function toast(message) {
    toastEl.textContent = message;
    toastEl.classList.add("show");

    clearTimeout(window.__toastTimer);

    window.__toastTimer = setTimeout(() => {
        toastEl.classList.remove("show");
    }, 3000);
}

function validIp(ip) {
    return /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/.test(ip);
}

function setStatus(message, color = "#ffb86b") {
    statusEl.textContent = message;
    statusEl.style.color = color;
}

function getNativePlugin() {
    if (!NativeRemote) {
        toast("Open NSYNC Android app to connect.");
        return null;
    }

    return NativeRemote;
}

// START GOOGLE TV PAIRING
document.getElementById("connect").addEventListener("click", async () => {

    const ip = ipInput.value.trim();

    if (!validIp(ip)) {
        toast("Enter a valid TV IP address.");
        return;
    }

    const plugin = getNativePlugin();

    if (!plugin) return;

    try {
        setStatus("CONNECTING...");
        connectionMessage.textContent = "Connecting to Google TV...";

        pinPanel.hidden = true;
        pairingStarted = false;
        paired = false;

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

// VERIFY TV PIN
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
        connectionMessage.textContent = "Verifying TV PIN...";

        const result = await plugin.finishPairing({
            pin: pin
        });

        if (result.state === "paired") {
            paired = true;
            pairingStarted = false;

            pinPanel.hidden = true;

            setStatus("PAIRED", "#63edbd");

            connectionMessage.textContent =
                "Google TV pairing completed.";

            toast("TV paired successfully.");

        } else {
            throw new Error(
                result.message || "PIN verification failed"
            );
        }

    } catch (error) {
        setStatus("PAIRING FAILED");

        connectionMessage.textContent =
            error.message || "PIN verification failed.";

        toast(error.message || "Incorrect PIN.");
    }
});

// CANCEL PAIRING
document.getElementById("cancelPairing").addEventListener("click", async () => {

    const plugin = getNativePlugin();

    if (!plugin) return;

    try {
        await plugin.cancelPairing();

        pairingStarted = false;
        paired = false;

        pinPanel.hidden = true;
        pinInput.value = "";

        setStatus("NOT CONNECTED");
        connectionMessage.textContent = "Pairing cancelled.";

        toast("Pairing cancelled.");

    } catch (error) {
        toast(error.message || "Could not cancel pairing.");
    }
});

// PIN INPUT FORMATTING
pinInput.addEventListener("input", () => {
    pinInput.value = pinInput.value
        .toUpperCase()
        .replace(/[^0-9A-F]/g, "")
        .slice(0, 6);
});

// REMOTE BUTTONS
document.querySelectorAll("[data-cmd]").forEach(button => {
    button.addEventListener("click", () => {

        if (!paired) {
            toast("Pair your TV first.");
            return;
        }

        toast("Remote control session is not implemented yet.");
    });
});
