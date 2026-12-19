import { useSyncExternalStore } from "react";
import { getPreferences } from "./preferences";
import labels from "./labels.json";

function subscribe(callback) {
  window.addEventListener("preferences-changed", callback);
  return () => window.removeEventListener("preferences-changed", callback);
}

export function usePreferences() {
  return useSyncExternalStore(subscribe, getPreferences);
}

export function translate(text) {
  const language = getPreferences().language;
  const index = language === "Hindi" ? 0 : language === "Gujarati" ? 1 : -1;
  return labels[text]?.[index] || text;
}
