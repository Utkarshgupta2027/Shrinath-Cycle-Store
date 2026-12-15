import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";

const PwaInstallContext = createContext(null);

function isAppInstalled() {
  const standalone = window.matchMedia("(display-mode: standalone)").matches
    || window.matchMedia("(display-mode: fullscreen)").matches
    || window.matchMedia("(display-mode: minimal-ui)").matches
    || navigator.standalone === true;
  return standalone || localStorage.getItem("pwa-installed") === "true";
}

export function PwaInstallProvider({ children }) {
  const [deferredPrompt, setDeferredPrompt] = useState(null);
  const [isInstalled, setIsInstalled] = useState(isAppInstalled);
  const [isInstalling, setIsInstalling] = useState(false);

  useEffect(() => {
    let mounted = true;
    const handleBeforeInstallPrompt = (event) => {
      event.preventDefault();
      setDeferredPrompt(event);
    };
    const handleAppInstalled = () => {
      localStorage.setItem("pwa-installed", "true");
      setIsInstalled(true);
      setDeferredPrompt(null);
    };

    window.addEventListener("beforeinstallprompt", handleBeforeInstallPrompt);
    window.addEventListener("appinstalled", handleAppInstalled);

    if (!isAppInstalled() && "getInstalledRelatedApps" in navigator) {
      navigator.getInstalledRelatedApps().then((apps) => {
        if (mounted && apps?.length) handleAppInstalled();
      }).catch(() => {});
    }

    return () => {
      mounted = false;
      window.removeEventListener("beforeinstallprompt", handleBeforeInstallPrompt);
      window.removeEventListener("appinstalled", handleAppInstalled);
    };
  }, []);

  const install = useCallback(async () => {
    if (!deferredPrompt || isInstalled || isInstalling) return;

    const prompt = deferredPrompt;
    setDeferredPrompt(null);
    setIsInstalling(true);
    try {
      await prompt.prompt();
      const { outcome } = await prompt.userChoice;
      if (outcome === "accepted") {
        localStorage.setItem("pwa-installed", "true");
        setIsInstalled(true);
      }
    } catch (error) {
      console.error("PWA installation prompt failed:", error);
    } finally {
      setIsInstalling(false);
    }
  }, [deferredPrompt, isInstalled, isInstalling]);

  const value = useMemo(() => ({
    canInstall: Boolean(deferredPrompt) && !isInstalled,
    isInstalled,
    isInstalling,
    install,
  }), [deferredPrompt, isInstalled, isInstalling, install]);

  return <PwaInstallContext.Provider value={value}>{children}</PwaInstallContext.Provider>;
}

export function usePwaInstall() {
  const context = useContext(PwaInstallContext);
  if (!context) throw new Error("usePwaInstall must be used inside PwaInstallProvider.");
  return context;
}
