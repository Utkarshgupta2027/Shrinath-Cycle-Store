import { translate } from "../utils/language";
import { subscribePush, googleCode } from "../api/settings";
import { applyPreferences } from "../utils/preferences";
import AppContext from "../Context/Context";
import React, { useEffect, useState } from "react";
import { API_BASE_URL } from "../config";
import axios from "../api/axiosInstance";
import { Link, useNavigate } from "react-router-dom";
import {
  FaBell,
  FaCloudDownloadAlt,
  FaCreditCard,
  FaDesktop,
  FaEdit,
  FaEnvelope,
  FaGoogle,
  FaHistory,
  FaKey,
  FaLanguage,
  FaLock,
  FaMapMarkerAlt,
  FaMobileAlt,
  FaMoon,
  FaShieldAlt,
  FaSignOutAlt,
  FaSms,
  FaSun,
  FaTrash,
  FaUser,
  FaUserSecret,
} from "react-icons/fa";
import {
  setAccessToken,
  getAuthHeaders,
  normalizeStoredUser,
  setStoredUser,
} from "../utils/auth";
import { downloadBlob } from "../utils/browser";
import { applyTheme, setAccountTheme, notifyThemeChange } from "../utils/theme";
import "../styles/components/Settings.css";

const API_BASE = API_BASE_URL;

const getErrorMessage = (error, fallbackMessage) => {
  const responseData = error?.response?.data;
  if (typeof responseData === "string" && responseData.trim()) return responseData;
  if (typeof responseData?.message === "string" && responseData.message.trim()) return responseData.message;
  if (typeof error?.message === "string" && error.message.trim()) return error.message;
  return fallbackMessage;
};

const defaultSettings = {
  emailNotifications: true,
  smsNotifications: true,
  pushNotifications: false,
  profileVisible: true,
  orderHistoryVisible: false,
  personalizedOffers: true,
  theme: "dark",
  language: "English",
  region: "India",
  paymentMethods: [
    { id: "upi", label: "UPI", detail: "Add UPI during checkout", type: "UPI" },
    { id: "store", label: "Pay at Store", detail: "Available for eligible orders", type: "Offline" },
  ],
  loginHistory: [],
  devices: [],
};

export default function Settings() {
  const navigate = useNavigate();
  const { logout, user, updateUser } = React.useContext(AppContext);
  const [settings, setSettings] = useState(defaultSettings);
  const [statusMessage, setStatusMessage] = useState("");
  const [errorMessage, setErrorMessage] = useState("");
  const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);
  const [savingProfile, setSavingProfile] = useState(false);
  const [savingPassword, setSavingPassword] = useState(false);
  const [deletingAccount, setDeletingAccount] = useState(false);
  const [profileForm, setProfileForm] = useState({
    name: "",
    email: "",
    phoneNumber: "",
  });
  const [passwordForm, setPasswordForm] = useState({
    currentPassword: "",
    newPassword: "",
    confirmPassword: "",
  });
  const [loadStatus, setLoadStatus] = useState("loading");
  const [reload, setReload] = useState(0);
  const [otp, setOtp] = useState(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (!user?.id) return;
    const controller = new AbortController();
    setLoadStatus("loading");
    axios.get(`${API_BASE}/api/auth/me/settings`, { signal: controller.signal })
      .then(({ data }) => {
        if (controller.signal.aborted) return;
        setSettings({ ...defaultSettings, ...data.preferences, devices: data.devices, loginHistory: data.loginHistory,
          twoFactorEnabled: data.twoFactorEnabled, googleClientId: data.googleClientId,
          googleLinked: data.googleLinked, pushKey: data.pushKey,
          pushNotifications: Boolean(data.pushSubscribed && data.preferences.pushNotifications),
        });
        applyPreferences(data.preferences);
        setAccountTheme(user.id, data.preferences.theme);
        setLoadStatus("ready");
      })
      .catch(() => { if (!controller.signal.aborted) setLoadStatus("error"); });
    return () => controller.abort();
  }, [user?.id, reload]);

  useEffect(() => {
    if (!user?.id) return;

    setProfileForm({
      name: user.name || user.username || "",
      email: user.email || "",
      phoneNumber: user.phoneNo || user.phoneNumber || "",
    });
  }, [user]);

  const changeOtp = async () => {
    setSaving(true);
    try {
      const { data } = await axios.post("/api/auth/me/login-otp", otp === null ? {} : { code: otp });
      if (data.sent) {
        setOtp("");
        showSuccess("Check your email for the verification code.");
      } else {
        setOtp(null);
        setSettings(prev => ({ ...prev, twoFactorEnabled: data.twoFactorEnabled }));
        showSuccess("Login verification updated.");
      }
    } catch {
      showError("Could not verify. Check the code or request a new email in a minute.");
    } finally { setSaving(false); }
  };

  const changeGoogle = async () => {
    setSaving(true);
    try {
      if (settings.googleLinked) await axios.delete("/api/auth/me/google");
      else await axios.post("/api/auth/me/google", { code: await googleCode(settings.googleClientId) });
      setSettings(prev => ({ ...prev, googleLinked: !prev.googleLinked }));
    } catch {
      showError("Google linking failed. Choose the verified email used on your store account.");
    } finally { setSaving(false); }
  };

  const updateSetting = async (key, value, message) => {
    if (saving) return;
    setSaving(true);
    try {
      if (key === "pushNotifications") {
        await subscribePush(settings.pushKey, value);
        setSettings(previous => ({ ...previous, pushNotifications: value }));
        showSuccess(message);
        return;
      }
      const { data } = await axios.patch(`${API_BASE}/api/auth/me/settings`, { [key]: value });
      setSettings(previous => ({ ...previous, ...data, pushNotifications: previous.pushNotifications }));
      applyPreferences(data);
      setAccountTheme(user.id, data.theme);
      showSuccess(message);
    } catch (error) {
      showError(key === "pushNotifications" ? error.message : "Could not save your preference. Please try again.");
    } finally {
      setSaving(false);
    }
  };

  const showSuccess = (message) => {
    setErrorMessage("");
    setStatusMessage(message);
    window.clearTimeout(showSuccess.timeoutId);
    showSuccess.timeoutId = window.setTimeout(() => setStatusMessage(""), 2600);
  };

  const showError = (message) => {
    setStatusMessage("");
    setErrorMessage(message);
    window.clearTimeout(showError.timeoutId);
    showError.timeoutId = window.setTimeout(() => setErrorMessage(""), 3800);
  };

  const handleProfileSubmit = async (event) => {
    event.preventDefault();

    if (!profileForm.name.trim() || !profileForm.email.trim() || !profileForm.phoneNumber.trim()) {
      showError("Name, email and phone number are required.");
      return;
    }

    try {
      setSavingProfile(true);
      const response = await axios.put(
        `${API_BASE}/api/auth/me/profile`,
        {
          name: profileForm.name.trim(),
          email: profileForm.email.trim(),
          phoneNumber: profileForm.phoneNumber.trim(),
        },
        { headers: getAuthHeaders() }
      );

      const updatedUser = normalizeStoredUser(response.data.user);
      updateUser(updatedUser);
      setStoredUser(updatedUser);
      if (response.data.token) setAccessToken(response.data.token);
      showSuccess("Profile updated successfully.");
    } catch (error) {
      showError(getErrorMessage(error, "Failed to update profile."));
    } finally {
      setSavingProfile(false);
    }
  };

  const handlePasswordSubmit = async (event) => {
    event.preventDefault();

    if (!passwordForm.currentPassword || !passwordForm.newPassword || !passwordForm.confirmPassword) {
      showError("Please fill all password fields.");
      return;
    }

    if (passwordForm.newPassword !== passwordForm.confirmPassword) {
      showError("New password and confirm password do not match.");
      return;
    }

    try {
      setSavingPassword(true);
      await axios.put(
        `${API_BASE}/api/auth/me/password`,
        {
          currentPassword: passwordForm.currentPassword,
          newPassword: passwordForm.newPassword,
        },
        { headers: getAuthHeaders() }
      );
      setPasswordForm({ currentPassword: "", newPassword: "", confirmPassword: "" });
      showSuccess("Password changed successfully.");
    } catch (error) {
      showError(getErrorMessage(error, "Failed to change password."));
    } finally {
      setSavingPassword(false);
    }
  };


  const revokeSessions = async (id) => {
    try {
      await axios.delete(`${API_BASE}/api/auth/me/sessions${id ? "/" + id : ""}`);
      if (!id) return handleLogout();
      setSettings(previous => ({ ...previous, devices: previous.devices.filter(device => device.id !== id) }));
      showSuccess("Device signed out.");
    } catch {
      showError("Could not sign out. Please try again.");
    }
  };

  const handleExportData = async () => {
    try {
      const { data: addresses } = await axios.get(`${API_BASE}/api/addresses`);
      const exportData = {
        user,
        settings: { ...settings, addresses },
        exportedAt: new Date().toISOString(),
      };
      const blob = new Blob([JSON.stringify(exportData, null, 2)], { type: "application/json" });
      downloadBlob(blob, `shreenath-user-data-${user.id}.json`);
      showSuccess("User data export prepared.");
    } catch {
      showError("Export is not available in this browser right now.");
    }
  };

  const handleLogout = async () => {
    await logout();
    applyTheme("dark");
    notifyThemeChange("dark");
    navigate("/login", { state: { resetAuthForm: Date.now() } });
  };

  const handleDeleteAccount = async () => {
    try {
      setDeletingAccount(true);
      await axios.delete(`${API_BASE}/api/auth/me`, { headers: getAuthHeaders() });
      await logout();
      applyTheme("dark");
      notifyThemeChange("dark");
      navigate("/register");
    } catch (error) {
      showError(getErrorMessage(error, "Failed to delete account."));
      setShowDeleteConfirm(false);
    } finally {
      setDeletingAccount(false);
    }
  };

  const formatDateTime = (value) => {
    if (!value) return "Unknown";
    const date = new Date(value);
    return Number.isNaN(date.getTime())
      ? "Unknown"
      : date.toLocaleString("en-IN", {
          day: "numeric",
          month: "short",
          hour: "2-digit",
          minute: "2-digit",
        });
  };

  if (!user) {
    return (
      <div className="settings-page">
        <div className="settings-container">
          <div className="settings-login-prompt">
            <FaLock />
            <h2>Login Required</h2>
            <p>Please login to access your settings.</p>
            <Link to="/login" className="settings-login-btn">Go to Login</Link>
          </div>
        </div>
      </div>
    );
  }

  if (loadStatus === "loading") return <div className="settings-page" role="status">Loading settings...</div>;
  if (loadStatus === "error") return (
    <div className="settings-page" role="alert">
      Could not load settings. <button onClick={() => setReload(value => value + 1)}>{translate("Retry")}</button>
    </div>
  );

  return (
    <div className={`settings-page ${settings.theme === "light" ? "light-surface" : "dark-surface"}`}>
      <div className="settings-container">
        <header className="settings-header">
          <div>
            <span className="settings-eyebrow">{translate("Account settings")}</span>
            <h1>{translate("Settings")}</h1>
            <p>Manage profile, security, privacy, devices, payments, and preferences.</p>
          </div>
          <div className="settings-header-user">
            <div className="settings-avatar">{(user.name || user.username || "U")[0].toUpperCase()}</div>
            <div>
              <strong>{user.name || user.username || "Customer"}</strong>
              <span>{user.email || "Email not set"}</span>
            </div>
          </div>
        </header>

        {statusMessage ? <div className="settings-banner success">{statusMessage}</div> : null}
        {errorMessage ? <div className="settings-banner error">{errorMessage}</div> : null}

        <section className="settings-section settings-wide">
          <div className="settings-section-title">
            <FaUser /> {translate("Profile Settings")}
          </div>
          <form className="settings-form settings-inline-form" onSubmit={handleProfileSubmit}>
            <label className="settings-field">
              <span>{translate("Name")}</span>
              <input value={profileForm.name} onChange={(event) => setProfileForm((current) => ({ ...current, name: event.target.value }))} />
            </label>
            <label className="settings-field">
              <span>{translate("Email")}</span>
              <input type="email" value={profileForm.email} onChange={(event) => setProfileForm((current) => ({ ...current, email: event.target.value }))} />
            </label>
            <label className="settings-field">
              <span>{translate("Phone")}</span>
              <input value={profileForm.phoneNumber} onChange={(event) => setProfileForm((current) => ({ ...current, phoneNumber: event.target.value }))} />
            </label>
            <button type="submit" className="settings-primary-btn" disabled={savingProfile}>
              <FaEdit /> {savingProfile ? "Saving..." : translate("Save Profile")}
            </button>
          </form>
        </section>

        <div className="settings-grid">
          <section className="settings-section">
            <div className="settings-section-title">
              <FaShieldAlt /> {translate("Password & Security")}
            </div>
            <form className="settings-form" onSubmit={handlePasswordSubmit}>
              <label className="settings-field">
                <span>{translate("Current Password")}</span>
                <input type="password" value={passwordForm.currentPassword} onChange={(event) => setPasswordForm((current) => ({ ...current, currentPassword: event.target.value }))} />
              </label>
              <label className="settings-field">
                <span>{translate("New Password")}</span>
                <input type="password" value={passwordForm.newPassword} onChange={(event) => setPasswordForm((current) => ({ ...current, newPassword: event.target.value }))} />
              </label>
              <label className="settings-field">
                <span>{translate("Confirm Password")}</span>
                <input type="password" value={passwordForm.confirmPassword} onChange={(event) => setPasswordForm((current) => ({ ...current, confirmPassword: event.target.value }))} />
              </label>
              <button type="submit" className="settings-primary-btn" disabled={savingPassword}>
                <FaKey /> {savingPassword ? "Updating..." : translate("Change Password")}
              </button>
            </form>
            <div className="settings-toggle-row">
              <div>
                <strong>{translate("Two-factor authentication (OTP)")}</strong>
                <span>{settings.twoFactorEnabled ? "Email verification enabled" : "Email verification off"}</span>
                {otp !== null && <input aria-label="Email code" value={otp} inputMode="numeric" maxLength={6}
                  onChange={event => setOtp(event.target.value)} />}
                <button className="settings-secondary-btn" disabled={saving || (otp !== null && !/^\d{6}$/.test(otp))} onClick={changeOtp}>
                  {otp !== null ? translate("Verify code") : settings.twoFactorEnabled ? translate("Disable OTP") : translate("Enable OTP")}
                </button>
                {otp !== null && <button onClick={() => setOtp(null)}>{translate("Cancel")}</button>}
              </div>
            </div>
          </section>

          <section className="settings-section">
            <div className="settings-section-title">
              <FaBell /> {translate("Notification Settings")}
            </div>
            <div className="settings-items">
              {[
                ["emailNotifications", "Email notifications", FaEnvelope],
                ["smsNotifications", "SMS notifications", FaSms],
                ["pushNotifications", "Push notifications", FaMobileAlt],
              ].map(([key, label, Icon]) => (
                <div className="settings-toggle-row" key={key}>
                  <div>
                    <strong><Icon /> {label}</strong>
                    <span>{key === "pushNotifications" ? "Order alerts on this browser" : "Receive important account and order updates"}</span>
                  </div>
                  <label className="toggle-switch">
                    <input
                      type="checkbox"
                      aria-label={label} disabled={saving} checked={settings[key]}
                      onChange={() => updateSetting(key, !settings[key], `${label} updated.`)}
                    />
                    <span className="toggle-slider" />
                  </label>
                </div>
              ))}
            </div>
          </section>
        </div>

        <section className="settings-section settings-wide">
          <div className="settings-section-title">
            <FaMapMarkerAlt /> {translate("Address Settings")}
          </div>
          <button className="settings-primary-btn" onClick={() => navigate("/addresses")}>{translate("Manage saved addresses")}</button>
        </section>

        <div className="settings-grid">
          <section className="settings-section">
            <div className="settings-section-title">
              <FaUserSecret /> {translate("Privacy Settings")}
            </div>
            {[
              ["profileVisible", "Manage data visibility", "Allow profile details in customer support tools"],
              ["orderHistoryVisible", "Account privacy options", "Share completed orders with support. Active orders remain visible for fulfilment."],
              ["personalizedOffers", "Personalized recommendations", "Use saved activity for product suggestions"],
            ].map(([key, label, desc]) => (
              <div className="settings-toggle-row" key={key}>
                <div>
                  <strong>{label}</strong>
                  <span>{desc}</span>
                </div>
                <label className="toggle-switch">
                  <input
                    type="checkbox"
                    aria-label={label} disabled={saving} checked={settings[key]}
                    onChange={() => updateSetting(key, !settings[key], "Privacy setting updated.")}
                  />
                  <span className="toggle-slider" />
                </label>
              </div>
            ))}
          </section>

          <section className="settings-section">
            <div className="settings-section-title">
              <FaCreditCard /> {translate("Payment Settings")}
            </div>
            <div className="settings-card-list">
              {settings.paymentMethods.map((method) => (
                <div className="settings-mini-card compact" key={method.id}>
                  <strong>{method.label}</strong>
                  <p>{method.type} · {method.detail}</p>
                </div>
              ))}
            </div>
          </section>
        </div>

        <div className="settings-grid">
          <section className="settings-section">
            <div className="settings-section-title">
              <FaLanguage /> {translate("Language & Region")}
            </div>
            <div className="settings-select-row">
              <label>
                {translate("Language")}
                <select aria-label="Language" disabled={saving} value={settings.language} onChange={(event) => updateSetting("language", event.target.value, "Language updated.")}>
                  <option>English</option>
                  <option>Hindi</option>
                  <option>Gujarati</option>
                </select>
              </label>
              <label>
                {translate("Region")}
                <select disabled={saving} value={settings.region} onChange={(event) => updateSetting("region", event.target.value, "Region updated.")}>
                  <option>India</option>
                  <option>United States</option>
                  <option>United Kingdom</option>
                </select>
              </label>
            </div>
          </section>

          <section className="settings-section">
            <div className="settings-section-title">
              <FaDesktop /> {translate("Theme Settings")}
            </div>
            <p className="settings-section-copy">
              Choose how ShreeNath Cycle Store looks for you. Changes apply instantly across the entire app.
            </p>
            <div className="theme-choice-row">
              <button
                className={`theme-card ${settings.theme === "dark" ? "active" : ""}`}
                onClick={() => updateSetting("theme", "dark", "Dark theme enabled.")}
                disabled={saving} aria-pressed={settings.theme === "dark"}
              >
                <div className="theme-card-preview theme-preview-dark">
                  <div className="theme-preview-bar" />
                  <div className="theme-preview-content">
                    <div className="theme-preview-line long" />
                    <div className="theme-preview-line short" />
                  </div>
                </div>
                <div className="theme-card-label">
                  <FaMoon />
                  <span>{translate("Dark")}</span>
                  {settings.theme === "dark" && <span className="theme-active-chip">{translate("Active")}</span>}
                </div>
                <p className="theme-card-desc">Easy on the eyes, great for night use</p>
              </button>

              <button
                className={`theme-card ${settings.theme === "light" ? "active" : ""}`}
                onClick={() => updateSetting("theme", "light", "Light theme enabled.")}
                disabled={saving} aria-pressed={settings.theme === "light"}
              >
                <div className="theme-card-preview theme-preview-light">
                  <div className="theme-preview-bar" />
                  <div className="theme-preview-content">
                    <div className="theme-preview-line long" />
                    <div className="theme-preview-line short" />
                  </div>
                </div>
                <div className="theme-card-label">
                  <FaSun />
                  <span>{translate("Light")}</span>
                  {settings.theme === "light" && <span className="theme-active-chip">{translate("Active")}</span>}
                </div>
                <p className="theme-card-desc">Clean and bright for daytime browsing</p>
              </button>
            </div>
          </section>

        </div>

        <div className="settings-grid">
          <section className="settings-section">
            <div className="settings-section-title">
              <FaGoogle /> {translate("Connected Accounts")}
            </div>
            <div className="settings-toggle-row">
              <div>
                <strong><FaGoogle /> Google</strong>
                {settings.googleClientId || settings.googleLinked ? (
                  <button className="settings-secondary-btn" disabled={saving} onClick={changeGoogle}>
                    {settings.googleLinked ? "Unlink Google" : "Link Google"}
                  </button>
                ) : <span>Google linking needs server configuration.</span>}
              </div>
            </div>
          </section>

          <section className="settings-section">
            <div className="settings-section-title">
              <FaCloudDownloadAlt /> {translate("Data Download")}
            </div>
            <p className="settings-section-copy">Export your profile, preferences, addresses, activity, and device settings as JSON.</p>
            <button className="settings-primary-btn full-width" onClick={handleExportData}>
              <FaCloudDownloadAlt /> {translate("Download User Data")}
            </button>
          </section>
        </div>

        <div className="settings-grid">
          <section className="settings-section">
            <div className="settings-section-title">
              <FaHistory /> {translate("Activity / Login History")}
            </div>
            <div className="activity-list">
              {settings.loginHistory.map((activity) => (
                <div className="activity-item" key={activity.id}>
                  <span>{activity.device}</span>
                  <strong>{formatDateTime(activity.time)}</strong>

                </div>
              ))}
            </div>
          </section>

          <section className="settings-section">
            <div className="settings-section-title">
              <FaDesktop /> {translate("Device Management")}
            </div>
            <div className="activity-list">
              {settings.devices.map((device) => (
                <div className="activity-item device-item" key={device.id}>
                  <span>{device.name}</span>
                  <strong>{device.current ? "This session" : "Active session"}</strong>
                  <small>Signed in {formatDateTime(device.signedIn)}</small>
                  <button onClick={device.current ? handleLogout : () => revokeSessions(device.id)}>{translate("Sign out")}</button>
                </div>
              ))}
            </div>
            <button className="settings-secondary-btn full-width" onClick={() => revokeSessions()}>
              <FaSignOutAlt /> {translate("Logout from all devices")}
            </button>
          </section>
        </div>

        <section className="settings-section danger-section">
          <div className="settings-section-title danger-title">
            <FaTrash /> {translate("Account Removal")}
          </div>
          <div className="danger-actions">
            <div>
              <strong>Delete account option</strong>
              <p>Permanently remove your account, wishlist, cart, and saved data.</p>
            </div>
            <button className="modal-delete" onClick={() => setShowDeleteConfirm(true)}>
              <FaTrash /> {translate("Delete Account")}
            </button>
          </div>
        </section>

        {showDeleteConfirm && (
          <div className="modal-overlay" onClick={() => setShowDeleteConfirm(false)}>
            <div className="modal-box" onClick={(event) => event.stopPropagation()}>
              <h3>Delete Account?</h3>
              <p>This action is permanent and cannot be undone. Your account, wishlist, and cart data will be removed.</p>
              <div className="modal-actions">
                <button className="modal-cancel" onClick={() => setShowDeleteConfirm(false)}>{translate("Cancel")}</button>
                <button className="modal-delete" onClick={handleDeleteAccount} disabled={deletingAccount}>
                  {deletingAccount ? "Deleting..." : "Yes, Delete"}
                </button>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
