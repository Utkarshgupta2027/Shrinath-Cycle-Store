import { applyPreferences, canPersonalize, legacyPreferences, removeImportedPreferences } from "./preferences";
import { translate } from "./language";

afterEach(() => { localStorage.clear(); applyPreferences({}); });

test("imports only valid preferences for the signed-in account", () => {
  localStorage.setItem("settingsCenter:3", JSON.stringify({
    theme: "light", language: "Hindi", region: "invalid", profileVisible: false,
    twoFactorEnabled: true, devices: ["fake"], connectedAccounts: { google: true },
  }));
  expect(legacyPreferences(4)).toEqual({});
  const migrated = legacyPreferences(3);
  expect(migrated).toEqual({ theme: "light", language: "Hindi", profileVisible: false });
  removeImportedPreferences(3, migrated);
  expect(legacyPreferences(3)).toEqual({});
});

test("account language and personalization reset on logout", () => {
  applyPreferences({ language: "Hindi", personalizedOffers: false });
  expect(document.documentElement.lang).toBe("hi");
  expect(translate("Cart")).not.toBe("Cart");
  expect(canPersonalize()).toBe(false);
  applyPreferences({ language: "Gujarati" });
  expect(document.documentElement.lang).toBe("gu");
  expect(translate("Settings")).not.toBe("Settings");
  applyPreferences({});
  expect(translate("Settings")).toBe("Settings");
});
