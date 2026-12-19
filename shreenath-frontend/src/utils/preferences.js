const flags = ["emailNotifications", "smsNotifications", "pushNotifications",
  "profileVisible", "orderHistoryVisible", "personalizedOffers"];
const choices = {
  language: ["English", "Hindi", "Gujarati"],
  region: ["India", "United States", "United Kingdom"],
  theme: ["light", "dark"],
};

export function legacyPreferences(id) {
  try {
    const stored = JSON.parse(localStorage.getItem("settingsCenter:" + id)) || {};
    return Object.fromEntries(Object.entries(stored).filter(([key, value]) =>
      flags.includes(key) ? typeof value === "boolean" :
        Object.hasOwn(choices, key) && choices[key].includes(value)));
  } catch { return {}; }
}

export function removeImportedPreferences(id, migrated) {
  const key = "settingsCenter:" + id;
  const old = JSON.parse(localStorage.getItem(key) || "{}");
  for (const field of Object.keys(migrated)) delete old[field];
  if (Object.keys(old).length) localStorage.setItem(key, JSON.stringify(old));
  else localStorage.removeItem(key);
}

let preferences = {};
export function applyPreferences(data) {
  preferences = data;
  document.documentElement.lang = ({ Hindi: "hi", Gujarati: "gu" })[data.language] || "en";
  window["ga-disable-" + process.env.REACT_APP_GA_MEASUREMENT_ID] = data.personalizedOffers === false;
  window.dispatchEvent(new Event("preferences-changed"));
}
export const getPreferences = () => preferences;
export const canPersonalize = () => preferences.personalizedOffers !== false;
