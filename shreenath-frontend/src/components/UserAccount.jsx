import { translate } from "../utils/language";
import AppContext from "../Context/Context";
import useListRequest from "../api/useListRequest";
import React, { useEffect, useState } from "react";
import { API_BASE_URL } from "../config";
import axios from "../api/axiosInstance";
import { Link, useNavigate } from "react-router-dom";
import {
  FaBell,
  FaBoxOpen,
  FaCreditCard,
  FaEdit,
  FaEnvelope,
  FaFileInvoice,
  FaHeadset,
  FaHeart,
  FaLock,
  FaMapMarkerAlt,
  FaPhoneAlt,
  FaQuestionCircle,
  FaRedoAlt,
  FaShieldAlt,
  FaShippingFast,
  FaSignInAlt,
  FaSignOutAlt,
  FaUndoAlt,
  FaUserCircle,
  FaUserShield,
} from "react-icons/fa";
import {
  setAccessToken,
  getAuthHeaders,
  isAdminUser,
  normalizeStoredUser,
  readStoredJson,
  setStoredUser,
} from "../utils/auth";
import "../styles/components/userAccount.css";

const API_BASE = API_BASE_URL;

const getAccountStorageKey = (userId, key) => `account:${userId}:${key}`;

const readStoredList = (userId, key, fallback) => {
  if (!userId) return fallback;

  const stored = readStoredJson(getAccountStorageKey(userId, key), null);
  return Array.isArray(stored) ? stored : fallback;
};

const getErrorMessage = (error, fallback) => {
  const data = error?.response?.data;
  if (typeof data === "string" && data.trim()) return data;
  if (typeof data?.message === "string" && data.message.trim()) return data.message;
  return fallback;
};

export default function UserAccount() {
  const navigate = useNavigate();
  const { logout, user, updateUser } = React.useContext(AppContext);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [showProfileForm, setShowProfileForm] = useState(false);
  const [showPasswordForm, setShowPasswordForm] = useState(false);
  const [paymentMethods, setPaymentMethods] = useState([]);
  const [notifications, setNotifications] = useState({
    orderUpdates: true,
    offers: true,
    priceDrops: true,
  });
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
  const userId = user?.id;
  const { items: orders, status: ordersStatus, retry: retryOrders } =
    useListRequest(userId ? `${API_BASE}/api/orders/user/${userId}` : null);
  useEffect(() => {
    if (!user?.id) return;

    setProfileForm({
      name: user.name || user.username || "",
      email: user.email || "",
      phoneNumber: user.phoneNo || user.phoneNumber || "",
    });

    setPaymentMethods(
      readStoredList(user.id, "payments", [
        { id: "upi", label: "UPI", detail: "Add UPI during checkout", default: true },
        { id: "cod", label: "Cash / Pay at Store", detail: "Available for eligible orders", default: false },
      ])
    );

    const savedNotifications = readStoredJson(
      getAccountStorageKey(user.id, "notifications"),
      null
    );
    if (savedNotifications) {
      setNotifications({
        orderUpdates: savedNotifications.orderUpdates ?? true,
        offers: savedNotifications.offers ?? true,
        priceDrops: savedNotifications.priceDrops ?? true,
      });
    } else {
      setNotifications({ orderUpdates: true, offers: true, priceDrops: true });
    }
  }, [user]);

  const showSuccess = (text) => {
    setError("");
    setMessage(text);
    window.clearTimeout(showSuccess.timeoutId);
    showSuccess.timeoutId = window.setTimeout(() => setMessage(""), 2800);
  };

  const showError = (text) => {
    setMessage("");
    setError(text);
    window.clearTimeout(showError.timeoutId);
    showError.timeoutId = window.setTimeout(() => setError(""), 3600);
  };

  const persistNotifications = (nextNotifications) => {
    setNotifications(nextNotifications);
    localStorage.setItem(getAccountStorageKey(userId, "notifications"), JSON.stringify(nextNotifications));
    showSuccess("Notification settings saved.");
  };

  const handleLogout = async () => {
    await logout();
    navigate("/login", { state: { resetAuthForm: Date.now() } });
  };

  const handleProfileSubmit = async (event) => {
    event.preventDefault();

    if (!profileForm.name.trim() || !profileForm.email.trim() || !profileForm.phoneNumber.trim()) {
      showError("Name, email, and phone are required.");
      return;
    }

    try {
      const response = await axios.put(
        `${API_BASE}/api/auth/me/profile`,
        {
          name: profileForm.name.trim(),
          email: profileForm.email.trim(),
          phoneNumber: profileForm.phoneNumber.trim(),
        },
        { headers: getAuthHeaders() }
      );

      const nextUser = normalizeStoredUser(response.data.user);
      updateUser(nextUser);
      setStoredUser(nextUser);
      if (response.data.token) {
        setAccessToken(response.data.token);
      }
      setShowProfileForm(false);
      showSuccess("Profile updated successfully.");
    } catch (err) {
      showError(getErrorMessage(err, "Could not update profile. Please try again."));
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
      await axios.put(
        `${API_BASE}/api/auth/me/password`,
        {
          currentPassword: passwordForm.currentPassword,
          newPassword: passwordForm.newPassword,
        },
        { headers: getAuthHeaders() }
      );
      setPasswordForm({ currentPassword: "", newPassword: "", confirmPassword: "" });
      setShowPasswordForm(false);
      showSuccess("Password changed successfully.");
    } catch (err) {
      showError(getErrorMessage(err, "Failed to change password."));
    }
  };

  const latestOrders = orders.slice(0, 3);

  if (!user) {
    return (
      <div className="user-account-page">
        <div className="account-container">
          <div className="account-login-card">
            <FaUserCircle />
            <h1>{translate("My Account")}</h1>
            <p>Please login to view your profile, orders, addresses, and support options.</p>
            <button className="account-primary-btn" onClick={() => navigate("/login")}>
              <FaSignInAlt /> Login to your account
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="user-account-page">
      <div className="account-container">
        <header className="account-hero">
          <div className="account-avatar">
            {(user.name || user.username || "U")[0].toUpperCase()}
          </div>
          <div className="account-hero-info">
            <span className="account-eyebrow">{translate("My Account")}</span>
            <h1>{user.name || user.username || "Customer"}</h1>
            <p><FaEnvelope /> {user.email || "Email not set"}</p>
            <p><FaPhoneAlt /> {user.phoneNo || user.phoneNumber || "Phone not set"}</p>
          </div>
          <div className="account-hero-actions">
            <button className="account-primary-btn" onClick={() => setShowProfileForm((value) => !value)}>
              <FaEdit /> {translate("Edit Profile")}
            </button>
            <button className="account-secondary-btn" onClick={() => setShowPasswordForm((value) => !value)}>
              <FaLock /> {translate("Change Password")}
            </button>
          </div>
        </header>

        {message && <div className="account-message success">{message}</div>}
        {error && <div className="account-message error">{error}</div>}

        {showProfileForm && (
          <section className="account-panel">
            <div className="account-section-title">
              <h2>{translate("Edit Profile")}</h2>
              <span>Update your basic profile details</span>
            </div>
            <form className="account-form grid-form" onSubmit={handleProfileSubmit}>
              <label>
                {translate("Name")}
                <input value={profileForm.name} onChange={(e) => setProfileForm((prev) => ({ ...prev, name: e.target.value }))} />
              </label>
              <label>
                {translate("Email")}
                <input type="email" value={profileForm.email} onChange={(e) => setProfileForm((prev) => ({ ...prev, email: e.target.value }))} />
              </label>
              <label>
                {translate("Phone")}
                <input value={profileForm.phoneNumber} onChange={(e) => setProfileForm((prev) => ({ ...prev, phoneNumber: e.target.value }))} />
              </label>
              <button className="account-primary-btn" type="submit">{translate("Save Profile")}</button>
            </form>
          </section>
        )}

        {showPasswordForm && (
          <section className="account-panel">
            <div className="account-section-title">
              <h2>{translate("Change Password")}</h2>
              <span>Keep your account secure</span>
            </div>
            <form className="account-form grid-form" onSubmit={handlePasswordSubmit}>
              <label>
                {translate("Current Password")}
                <input type="password" value={passwordForm.currentPassword} onChange={(e) => setPasswordForm((prev) => ({ ...prev, currentPassword: e.target.value }))} />
              </label>
              <label>
                {translate("New Password")}
                <input type="password" value={passwordForm.newPassword} onChange={(e) => setPasswordForm((prev) => ({ ...prev, newPassword: e.target.value }))} />
              </label>
              <label>
                {translate("Confirm Password")}
                <input type="password" value={passwordForm.confirmPassword} onChange={(e) => setPasswordForm((prev) => ({ ...prev, confirmPassword: e.target.value }))} />
              </label>
              <button className="account-primary-btn" type="submit">{translate("Update Password")}</button>
            </form>
          </section>
        )}

        <section className="account-grid">
          <article className="account-panel">
            <div className="account-section-title">
              <h2>{translate("Personal Details")}</h2>
              <span>Name, phone, email</span>
            </div>
            <div className="personal-details-list">
              <div><span>{translate("Name")}</span><strong>{user.name || user.username || "Not set"}</strong></div>
              <div><span>{translate("Phone")}</span><strong>{user.phoneNo || user.phoneNumber || "Not set"}</strong></div>
              <div><span>{translate("Email")}</span><strong>{user.email || "Not set"}</strong></div>
              <div><span>{translate("Role")}</span><strong className="account-role">{user.role || "CUSTOMER"}</strong></div>
            </div>
          </article>

          <article className="account-panel shortcut-panel">
            <div className="account-section-title">
              <h2>{translate("Quick Shortcuts")}</h2>
              <span>Fast access</span>
            </div>
            <Link to="/wishlist" className="shortcut-card"><FaHeart /> Wishlist shortcut</Link>
            <Link to="/orders" className="shortcut-card"><FaBoxOpen /> {translate("Full order history")}</Link>
            {isAdminUser(user) && <Link to="/admin" className="shortcut-card"><FaUserShield /> {translate("Admin Panel")}</Link>}
          </article>
        </section>

        <section className="account-panel">
          <div className="account-section-title">
            <h2>{translate("Address Management")}</h2>
            <span>Add, edit, or delete delivery addresses</span>
          </div>

          <Link className="account-primary-btn" to="/addresses"><FaMapMarkerAlt /> {translate("Manage saved addresses")}</Link>
        </section>

        <section className="account-panel">
          <div className="account-section-title">
            <h2>{translate("My Orders")}</h2>
            <span>Order history, status, tracking, invoice</span>
          </div>

          {ordersStatus === "loading" ? (
            <div className="account-empty-inline">Loading orders...</div>
          ) : ordersStatus === "error" ? (
            <div className="account-empty-inline" role="alert">
              Unable to load orders. <button type="button" onClick={retryOrders}>{translate("Retry")}</button>
            </div>
          ) : latestOrders.length > 0 ? (
            <div className="account-order-list">
              {latestOrders.map((order) => (
                <article className="account-order-card" key={order.id}>
                  <div>
                    <span className="order-number">Order #{order.id}</span>
                    <strong>{order.status || "PLACED"}</strong>
                    <p>Total: Rs. {Number(order.totalAmount || 0).toLocaleString("en-IN")}</p>
                  </div>
                  <div className="order-detail-actions">
                    <span><FaShippingFast /> Tracking: TRK-{order.id}-SC</span>
                    <span><FaFileInvoice /> Invoice ready</span>
                    <button onClick={() => navigate("/orders")}>{translate("View Details")}</button>
                  </div>
                </article>
              ))}
            </div>
          ) : (
            <div className="account-empty-inline">No orders yet. Your order history will appear here.</div>
          )}
        </section>

        <section className="account-grid">
          <article className="account-panel">
            <div className="account-section-title">
              <h2>{translate("Saved Payment Methods")}</h2>
              <span>Optional checkout helpers</span>
            </div>
            <div className="payment-list">
              {paymentMethods.map((method) => (
                <div className="payment-card" key={method.id}>
                  <FaCreditCard />
                  <div>
                    <strong>{method.label}</strong>
                    <p>{method.detail}</p>
                  </div>
                </div>
              ))}
            </div>
          </article>

          <article className="account-panel">
            <div className="account-section-title">
              <h2>Notifications / Alerts</h2>
              <span>Choose what we should send</span>
            </div>
            {[
              ["orderUpdates", "Order status updates"],
              ["offers", "Offers and coupons"],
              ["priceDrops", "Wishlist price drop alerts"],
            ].map(([key, label]) => (
              <label className="notification-toggle" key={key}>
                <span><FaBell /> {label}</span>
                <input
                  type="checkbox"
                  checked={notifications[key]}
                  onChange={() => persistNotifications({ ...notifications, [key]: !notifications[key] })}
                />
              </label>
            ))}
          </article>
        </section>

        <section className="account-grid">
          <article className="account-panel service-panel">
            <FaUndoAlt />
            <h2>{translate("Returns & Refunds")}</h2>
            <p>Request return support within eligible return windows. Refunds are processed after item inspection.</p>
            <button onClick={() => navigate("/orders")} className="account-secondary-btn">
              <FaRedoAlt /> View return eligible orders
            </button>
          </article>

          <article className="account-panel service-panel">
            <FaHeadset />
            <h2>{translate("Help & Support")}</h2>
            <p>Need help with orders, warranty, payment, or delivery? Contact Shreenath Cycle Store.</p>
            <a href="tel:+917052050415" className="account-secondary-btn">
              <FaQuestionCircle /> Call +91 70520 50415
            </a>
          </article>
        </section>

        <section className="logout-section">
          <div>
            <FaShieldAlt />
            <span>Secure account controls</span>
          </div>
          <button className="logout-btn" onClick={handleLogout}>
            <FaSignOutAlt /> {translate("Logout")}
          </button>
        </section>
      </div>
    </div>
  );
}
