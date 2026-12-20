const NativeRemote = window.Capacitor?.registerPlugin?.("NsyncRemote");
const ipInput = document.getElementById("ip");
const statusEl = document.getElementById("status");
const toastEl = document.getElementById("toast");
let connected = false;

function toast(message){
  toastEl.textContent = message;
  toastEl.classList.add("show");
  clearTimeout(window.__toastTimer);
  window.__toastTimer = setTimeout(()=>toastEl.classList.remove("show"),2300);
}
function validIp(ip){ return /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/.test(ip); }

document.getElementById("connect").addEventListener("click", async()=>{
  const ip = ipInput.value.trim();
  if(!validIp(ip)){toast("Enter a valid TV IP address.");return;}
  if(!NativeRemote){toast("Open this app on Android to use native Wi-Fi control.");return;}
  try{
    const result = await NativeRemote.testConnection({ip});
    connected = !!result.connected;
    statusEl.textContent = connected ? "CONNECTED" : "NOT CONNECTED";
    statusEl.style.color = connected ? "#63edbd" : "#ffb86b";
    toast(connected ? "Roku device responded." : "No response. Check IP and Wi-Fi.");
  }catch(e){connected=false;toast(e.message || "Connection failed.");}
});

document.querySelectorAll("[data-cmd]").forEach(button=>{
  button.addEventListener("click", async()=>{
    if(!NativeRemote){toast("Android native remote connection is required.");return;}
    const ip=ipInput.value.trim();
    if(!validIp(ip)){toast("Connect to your TV first.");return;}
    try{
      await NativeRemote.sendCommand({ip,command:button.dataset.cmd});
    }catch(e){toast(e.message || "Command failed.");}
  });
});