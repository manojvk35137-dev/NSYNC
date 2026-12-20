NSYNC UNIVERSAL TV REMOTE — STARTER PHASE

What this starter does:
- Premium remote UI.
- Manual local IP connection.
- Native Android bridge for Roku ECP commands (port 8060).
- Power, Home, Back, D-pad, volume and media keys.

IMPORTANT:
This is NOT yet a universal all-brand remote. This phase targets Roku TV / Roku players that have Network Access enabled. Samsung Tizen, LG webOS, Google/Android TV, Fire TV and IR-only TVs require separate connection implementations and, in some cases, pairing or an IR blaster.

Integration:
1. Copy www/index.html, www/style.css and www/script.js into your existing web build folder/source and ensure your build copies them into the Capacitor webDir.
2. Copy NsyncRemotePlugin.java and MainActivity.java into the matching Android package folder. If your existing MainActivity has code, merge registerPlugin(NsyncRemotePlugin.class) into it instead of overwriting.
3. Add the permissions/usesCleartextTraffic notes from AndroidManifest.xml.additions.txt to your existing AndroidManifest.xml.
4. Ensure your package.json build step copies the web files to www/.
5. Run npm install, npm run build, npx cap sync android, then build the APK.

To find a Roku IP: Roku Settings > Network > About.
Phone and TV must be on the same Wi-Fi. TV network remote access must be enabled.
The code is a starter and needs testing against your actual Android project and TV model.
