import api from "./axiosInstance";

export async function subscribePush(key, enabled) {
  if (!key || !("serviceWorker" in navigator) || !window.PushManager || !window.Notification)
    throw new Error("Web push is unavailable on this browser or server.");
  if (enabled && await Notification.requestPermission() !== "granted")
    throw new Error("Allow notifications in your browser settings.");
  const registration = await navigator.serviceWorker.getRegistration();
  if (!registration?.active) throw new Error("A running service worker is required. Reload the production app.");
  let subscription = await registration.pushManager.getSubscription();
  if (enabled && !subscription) {
    subscription = await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: key });
  }
  await api.put("/api/auth/me/push", { endpoint: enabled ? subscription.endpoint : null });
  if (!enabled && subscription) await subscription.unsubscribe();
}

export function googleCode(clientId) {
  return new Promise((resolve, reject) => {
    const fail = () => reject(new Error("Google authorization cancelled or unavailable."));
    const open = () => window.google.accounts.oauth2.initCodeClient({
      client_id: clientId,
      scope: "openid email",
      ux_mode: "popup",
      callback: result => result.code ? resolve(result.code) : fail(),
      error_callback: fail,
    }).requestCode();
    if (window.google?.accounts?.oauth2) return open();
    const script = document.createElement("script");
    script.src = "https://accounts.google.com/gsi/client";
    script.onload = open;
    script.onerror = fail;
    document.head.appendChild(script);
  });
}
