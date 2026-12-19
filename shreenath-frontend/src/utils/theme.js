import { getStoredUser } from "./auth";

export const THEME_EVENT = "app-theme-change";
export const DEFAULT_THEME = "dark";


export function normalizeTheme(theme) {
  return theme === "light" ? "light" : "dark";
}

let accountId = null;
let accountTheme = DEFAULT_THEME;

export function setAccountTheme(id, theme) {
  accountId = id;
  accountTheme = normalizeTheme(theme);
  applyTheme(accountTheme);
  notifyThemeChange(accountTheme);
}

export function getStoredTheme(user = getStoredUser()) {
  if (!user?.id) {
    return DEFAULT_THEME;
  }

  return accountId === user.id ? accountTheme : DEFAULT_THEME;
}

export function applyTheme(theme) {
  const nextTheme = normalizeTheme(theme);
  document.body.classList.remove("app-theme-light", "app-theme-dark", "settings-light-mode");
  document.body.classList.add(`app-theme-${nextTheme}`);
  if (nextTheme === "light") {
    document.body.classList.add("settings-light-mode");
  }
  document.documentElement.setAttribute("data-theme", nextTheme);
  return nextTheme;
}

export function syncThemeFromStorage() {
  return applyTheme(getStoredTheme());
}

export function notifyThemeChange(theme) {
  const nextTheme = normalizeTheme(theme);
  window.dispatchEvent(new CustomEvent(THEME_EVENT, { detail: nextTheme }));
}
