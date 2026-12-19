import { translate } from "../utils/language";
import apiFetch from "../api/apiFetch";
import React, { useCallback, useEffect, useMemo, useState, useContext } from "react";
import { API_BASE_URL } from "../config";
import { useLocation, useNavigate } from "react-router-dom";
import {
  FaArrowLeft,
  FaCheckCircle,
  FaCreditCard,
  FaLock,
  FaMapMarkerAlt,
  FaMoneyBillWave,
  FaPlus,
  FaShieldAlt,
  FaShoppingBag,
  FaStar,
  FaTag,
  FaTruck,
} from "react-icons/fa";
import { readStoredJson } from "../utils/auth";
import AppContext from "../Context/Context";
import { trackOrderPlaced } from "../utils/analytics";
import { gaTrackCheckoutStart, gaTrackPurchase } from "../utils/googleAnalytics";
import "../styles/components/CheckoutPopup.css";

const API_BASE = `${API_BASE_URL}/api`;
const DELIVERY_OPTIONS = {
  standard: { label: "Standard Delivery", detail: "2-5 business days", charge: null },
  express: { label: "Express Delivery", detail: "1-2 business days", charge: 199 },
};
const PAYMENT_METHODS = [
  { key: "cod", label: "Cash on Delivery (COD)", icon: <FaMoneyBillWave />, detail: "Pay when your order arrives" },
  { key: "razorpay", label: "Razorpay", icon: <FaCreditCard />, detail: "UPI, cards, net banking and wallets" },
];

const getAccountKey = (userId, key) => `account:${userId}:${key}`;
const formatMoney = (value) => `Rs. ${Number(value || 0).toLocaleString("en-IN")}`;

function CheckoutPopup() {
  const navigate = useNavigate();
  const initialCoupon = useLocation().state?.couponCode || "";
  const { user, clearCart, fetchCart, cart: contextCart } = useContext(AppContext);
  const userId = user?.id;

  const [cartItems, setCartItems] = useState([]);
  const [loadingCart, setLoadingCart] = useState(true);
  const [savedAddresses, setSavedAddresses] = useState([]);
  const [selectedAddressId, setSelectedAddressId] = useState("");
  const [addressForm, setAddressForm] = useState({
    label: "Home",
    name: user?.name || user?.username || "",
    phone: user?.phoneNo || user?.phoneNumber || "",
    line1: "",
    city: "",
    state: "",
    pincode: "",
  });
  const [locationError, setLocationError] = useState("");
  const [pinStatus, setPinStatus] = useState(null);
  const [pinLoading, setPinLoading] = useState(false);
  const [dynamicCharges, setDynamicCharges] = useState({ standard: null, express: null });
  const [deliveryOption, setDeliveryOption] = useState("standard");
  const [couponCode, setCouponCode] = useState(initialCoupon);
  const [appliedCoupon, setAppliedCoupon] = useState("");
  const [couponMessage, setCouponMessage] = useState("");
  const [paymentMethod, setPaymentMethod] = useState("cod");
  const [savePaymentMethod, setSavePaymentMethod] = useState(false);
  const [acceptTerms, setAcceptTerms] = useState(true);
  const [placing, setPlacing] = useState(false);
  const [confirmation, setConfirmation] = useState(null);
  const [showAlert, setShowAlert] = useState(false);
  const [countdown, setCountdown] = useState(3);
  const [summary, setSummary] = useState({ subtotal: 0, discountAmount: 0, deliveryCharges: 0, finalTotal: 0 });
  const [pageMessage, setPageMessage] = useState("");

  const [savingAddress, setSavingAddress] = useState(false);
  const [addressError, setAddressError] = useState(false);
  const loadSavedAddresses = useCallback(async () => {
    if (!userId) return;
    setAddressError(false);
    try {
      const res = await apiFetch(`${API_BASE}/addresses`);
      if (!res.ok) throw new Error();
      const addresses = await res.json();
      if (!Array.isArray(addresses)) throw new Error();
      setSavedAddresses(addresses);
      const def = addresses.find(a => a.isDefault || a.default) || addresses[0];
      if (def) {
        setSelectedAddressId(def.id);
        setAddressForm(def);
      }
    } catch {
      setAddressError(true);
    }
  }, [userId]);

  useEffect(() => { loadSavedAddresses(); }, [loadSavedAddresses]);

  const normalizeCartItems = (cart) => {
    if (!cart?.items) return [];
    return cart.items.map((ci) => ({ ...ci.product, variant: ci.variant, quantity: ci.quantity }));
  };

  // Auto-redirect to /orders after order success alert
  useEffect(() => {
    if (!showAlert || !userId) return;
    setCountdown(3);
    const interval = setInterval(() => {
      setCountdown((c) => {
        if (c <= 1) {
          clearInterval(interval);
          navigate("/orders");
          return 0;
        }
        return c - 1;
      });
    }, 1000);
    return () => clearInterval(interval);
  }, [showAlert, navigate, userId]);
  const localSubtotal = useMemo(
    () => cartItems.reduce((sum, item) => sum + (Number(item.price) || 0) * (Number(item.quantity) || 1), 0),
    [cartItems]
  );

  const selectedDeliveryCharge = useMemo(() => {
    if (deliveryOption === "express") {
      return dynamicCharges.express !== null ? dynamicCharges.express : DELIVERY_OPTIONS.express.charge;
    }
    return dynamicCharges.standard !== null ? dynamicCharges.standard : 0;
  }, [deliveryOption, dynamicCharges]);

  const finalTotal = useMemo(
    () => Math.max(localSubtotal - Number(summary.discountAmount || 0) + selectedDeliveryCharge, 0),
    [localSubtotal, selectedDeliveryCharge, summary.discountAmount]
  );

  const deliveryEstimate = useMemo(() => {
    const start = new Date();
    const end = new Date();
    end.setDate(start.getDate() + (deliveryOption === "express" ? 2 : 5));
    return deliveryOption === "express"
      ? `Arrives by ${end.toLocaleDateString("en-IN", { day: "numeric", month: "short" })}`
      : `Estimated ${start.toLocaleDateString("en-IN", { day: "numeric", month: "short" })} - ${end.toLocaleDateString("en-IN", { day: "numeric", month: "short" })}`;
  }, [deliveryOption]);

  const fetchCartSummary = useCallback(async (code = "", items = []) => {
    if (!userId) {
      const subtotal = items.reduce((sum, item) => sum + (Number(item.price) || 0) * (Number(item.quantity) || 1), 0);
      setSummary({ subtotal, discountAmount: 0, deliveryCharges: 0, finalTotal: subtotal });
      setAppliedCoupon("");
      if (code) setCouponMessage("Coupons require a signed-in account.");
      return;
    }
    try {
      const res = await apiFetch(`${API_BASE}/cart/summary?${new URLSearchParams({ userId, couponCode: code || "" })}`);
      const data = res.ok ? await res.json() : null;
      if (!data) throw new Error("Summary unavailable");
      setSummary(data);
      setAppliedCoupon(data.couponCode || "");
      if (code) setCouponMessage(data.couponMessage || "");
    } catch {
      // Fallback: call coupon validate API directly
      const subtotal = items.reduce((sum, item) => sum + (Number(item.price) || 0) * (Number(item.quantity) || 1), 0);
      try {
        if (code) {
          const valRes = await apiFetch(`${API_BASE}/coupon/validate`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ code, userId, subtotal }),
          });
          const v = valRes.ok ? await valRes.json() : { valid: false, discountAmount: 0, appliedCode: "", message: "Coupon validation failed." };
          const deliveryCharges = 0;
          setSummary({ subtotal, discountAmount: v.discountAmount || 0, deliveryCharges, finalTotal: Math.max(subtotal - (v.discountAmount || 0) + deliveryCharges, 0) });
          setAppliedCoupon(v.appliedCode || "");
          setCouponMessage(v.message || "");
        } else {
          const deliveryCharges = 0;
          setSummary({ subtotal, discountAmount: 0, deliveryCharges, finalTotal: subtotal + deliveryCharges });
          setAppliedCoupon("");
        }
      } catch {
        const deliveryCharges = 0;
        setSummary({ subtotal, discountAmount: 0, deliveryCharges, finalTotal: subtotal + deliveryCharges });
        setAppliedCoupon("");
        setCouponMessage(code ? "Coupon validation failed." : "");
      }
    }
  }, [userId]);

  useEffect(() => {
    if (!userId) {
      const items = Array.isArray(contextCart) ? contextCart : [];
      setCartItems(items);
      fetchCartSummary(initialCoupon, items);
      const subtotal = items.reduce((sum, item) => sum + (Number(item.price) || 0) * (Number(item.quantity) || 1), 0);
      gaTrackCheckoutStart(items, subtotal);
      setLoadingCart(false);
      return;
    }
    apiFetch(`${API_BASE}/cart/users/${userId}`)
      .then((res) => { if (!res.ok) throw new Error("Failed to fetch cart"); return res.json(); })
      .then((data) => {
        const items = normalizeCartItems(data);
        setCartItems(items);
        fetchCartSummary(initialCoupon, items);
        // GA4: begin_checkout event after cart loads
        const localSubtotalGA = items.reduce((sum, item) => sum + (Number(item.price) || 0) * (Number(item.quantity) || 1), 0);
        gaTrackCheckoutStart(items, localSubtotalGA);
      })
      .catch(() => setPageMessage("Could not load your cart. Please go back and try again."))
      .finally(() => setLoadingCart(false));
  }, [contextCart, fetchCartSummary, userId, initialCoupon]);

  // PIN auto-fill + serviceability check + dynamic shipping charge
  useEffect(() => {
    const pin = addressForm.pincode.trim();
    if (!/^\d{6}$/.test(pin)) { setPinLoading(false); setPinStatus(null); setDynamicCharges({ standard: null, express: null }); return; }
    const controller = new AbortController();
    const { signal } = controller;
    setPinLoading(true);
    const timer = setTimeout(async () => {
      try {
        const svcRes = await apiFetch(`${API_BASE}/shipping/check-pincode?pincode=${pin}`, { signal });
        const svcData = svcRes.ok ? await svcRes.json() : null;
        if (signal.aborted) return;
        if (!svcData) throw new Error();
        if (svcData.serviceable) {
          setPinStatus({ serviceable: true, city: svcData.city, state: svcData.state });
          if (svcData.city) setAddressForm((prev) => ({ ...prev, city: prev.city || svcData.city, state: prev.state || svcData.state }));
          
          const stdRes = await apiFetch(`${API_BASE}/shipping/shipping-charge?pincode=${pin}&deliveryOption=standard`, { signal });
          const stdData = stdRes.ok ? await stdRes.json() : null;
          const expRes = await apiFetch(`${API_BASE}/shipping/shipping-charge?pincode=${pin}&deliveryOption=express`, { signal });
          const expData = expRes.ok ? await expRes.json() : null;
          
          if (signal.aborted) return;
          setDynamicCharges({
            standard: stdData?.charge !== undefined ? stdData.charge : null,
            express: expData?.charge !== undefined ? expData.charge : null
          });
        } else {
          setPinStatus({ serviceable: false });
          setDynamicCharges({ standard: null, express: null });
          // Still try India Post for city/state autofill
          const ipRes = await apiFetch(`https://api.postalpincode.in/pincode/${pin}`, { signal });
          const ipData = ipRes.ok ? await ipRes.json() : null;
          const post = ipData?.[0]?.PostOffice?.[0];
          if (!signal.aborted && post) setAddressForm((prev) => ({ ...prev, city: prev.city || post.District || post.Name || "", state: prev.state || post.State || "" }));
        }
      } catch { if (!signal.aborted) setPinStatus(null); } finally { if (!signal.aborted) setPinLoading(false); }
    }, 600);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [addressForm.pincode]);

  const getFullAddress = () =>
    [addressForm.name, addressForm.phone, addressForm.line1, addressForm.city, addressForm.state, addressForm.pincode]
      .filter(Boolean).join(", ");

  const handleSelectAddress = (addressId) => {
    setSelectedAddressId(addressId);
    const address = savedAddresses.find((item) => item.id === addressId);
    if (address) setAddressForm((prev) => ({ ...prev, ...address }));
  };

  const handleSaveAddress = async () => {
    if (!userId || savingAddress) return;
    const error = validateForm();
    if (error) { setLocationError(error); return; }
    setSavingAddress(true);
    setLocationError("");
    try {
      const path = selectedAddressId ? `/addresses/${selectedAddressId}` : "/addresses";
      const res = await apiFetch(API_BASE + path, {
        method: selectedAddressId ? "PUT" : "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(addressForm),
      });
      if (!res.ok) throw new Error();
      const saved = await res.json();
      if (!saved?.id) throw new Error();
      setSelectedAddressId(saved.id);
      setSavedAddresses(prev => [saved, ...prev.filter(a => a.id !== saved.id)]);
      setPageMessage("Address saved.");
    } catch {
      setLocationError("Could not save the address. Please try again.");
    } finally {
      setSavingAddress(false);
    }
  };
  const getUserLocation = () => {
    if (!("geolocation" in navigator)) { setLocationError("Geolocation not supported. Please enter your address manually."); return; }
    navigator.geolocation.getCurrentPosition(
      async (pos) => {
        const { latitude, longitude } = pos.coords;
        try {
          const res = await apiFetch(`https://nominatim.openstreetmap.org/reverse?lat=${latitude}&lon=${longitude}&format=json`);
          const data = await res.json();
          const addr = data.address || {};
          setAddressForm((prev) => ({
            ...prev,
            line1: [addr.house_number, addr.road, addr.suburb || addr.neighbourhood].filter(Boolean).join(", "),
            city: addr.city || addr.town || addr.village || "",
            state: addr.state || "",
            pincode: addr.postcode || "",
          }));
          setLocationError("");
        } catch { setLocationError("Unable to detect location. Please enter your address manually."); }
      },
      () => setLocationError("Location access denied. Please enter your address manually.")
    );
  };

  const handleApplyCoupon = (event) => { event.preventDefault(); fetchCartSummary(couponCode, cartItems); };

  const handleSavePaymentMethod = () => {
    if (!userId || !savePaymentMethod) return;
    const key = getAccountKey(userId, "payments");
    const saved = readStoredJson(key, []);
    const method = PAYMENT_METHODS.find((item) => item.key === paymentMethod);
    if (!method || saved.some((item) => item.id === method.key)) return;
    localStorage.setItem(key, JSON.stringify([...saved, { id: method.key, label: method.label, detail: method.detail, type: method.key.toUpperCase() }]));
  };

  const validateForm = () => {
    if (!addressForm.name.trim()) return "Receiver name is required.";
    if (!addressForm.phone.trim()) return "Phone number is required.";
    if (!addressForm.line1.trim()) return "Address line is required.";
    if (!addressForm.city.trim()) return "City is required.";
    if (!addressForm.state.trim()) return "State is required.";
    if (!addressForm.pincode.trim()) return "Pincode is required.";
    return "";
  };

  const handleConfirm = async () => {
    if (placing || confirmation) return;
    if (cartItems.length === 0) { setPageMessage("Your cart is empty. Add some products first."); navigate("/"); return; }
    if (!userId && paymentMethod !== "cod") {
      setPageMessage("Guest checkout currently supports Cash on Delivery. Sign in to pay online.");
      return;
    }
    const validationError = validateForm();
    if (validationError) {
      setLocationError(validationError);
      document.querySelector(".address-form-grid")?.scrollIntoView({ behavior: "smooth" });
      return;
    }
    if (!acceptTerms) { setPageMessage("Please accept the terms and policies before placing your order."); return; }

    const finalAddress = getFullAddress();
    const order = {
      ...(userId ? { userId } : {}),
      items: cartItems.map((item) => ({ productId: item.id, variant: item.variant, quantity: item.quantity || 1 })),
      couponCode: appliedCoupon,
      deliveryOption,
      paymentMethod,
      address: `${finalAddress} | Delivery: ${DELIVERY_OPTIONS[deliveryOption].label} | Payment: ${PAYMENT_METHODS.find((m) => m.key === paymentMethod)?.label}`,
      totalAmount: finalTotal,
      deliveryCharges: selectedDeliveryCharge,
    };

    if (paymentMethod !== "cod") {
      navigate("/makepayment", { state: { order, savePaymentMethod, cartItems: cartItems.map(({ id, name, price, quantity }) => ({ id, name, price, quantity })) } });
      return;
    }

    setPlacing(true);
    try {
      const res = await apiFetch(`${API_BASE}/orders${userId ? "" : "/guest"}`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(order) });
      if (res.ok) {
        const placedOrder = await res.json();
        if (!placedOrder?.id || !Number.isFinite(placedOrder.totalAmount)) {
          setPageMessage("Order confirmation unavailable. Check your order before trying again.");
          return;
        }
        const conf = { id: placedOrder.id, total: placedOrder.totalAmount, estimate: deliveryEstimate };
        setConfirmation(conf);
        setCartItems([]);
        setShowAlert(true);
        if (userId) fetchCart();
        else clearCart();
        trackOrderPlaced();
        gaTrackPurchase({ orderId: conf.id, total: conf.total, items: cartItems, coupon: appliedCoupon || "" });
        if (savePaymentMethod) {
          try { handleSavePaymentMethod(); } catch { setPageMessage("Payment preference could not be saved."); }
        }
      } else {
        const errorMessage = await res.text();
        setPageMessage(errorMessage || "Failed to place order. Please try again.");
      }
    } catch { setPageMessage("Order status unknown. Check your orders or contact support before trying again."); }
    finally { setPlacing(false); }
  };

  const oneClickCheckout = () => {
    if (savedAddresses.length > 0 && cartItems.length > 0) handleConfirm();
    else setLocationError("Save or select an address before using one-click checkout.");
  };

  return (
    <div className="checkout-page">
      <div className="checkout-container">
        <button className="back-link" onClick={() => navigate(-1)}>
          <FaArrowLeft /> {translate("Back to Cart")}
        </button>

        <header className="checkout-header">
          <div>
            <span className="checkout-eyebrow">{translate("Secure checkout")}</span>
            <h1>{translate("Checkout")}</h1>
            <p>Review delivery, coupons, payment, and policies before placing your order.</p>
          </div>
          <div className="checkout-header-badge"><FaLock /> 256-bit secure order flow</div>
        </header>

        {pageMessage && <div className="coupon-message">{pageMessage}</div>}

        {/* ── Order Success Alert Dialog ── */}
        {showAlert && confirmation && (
          <div className="order-success-overlay" role="dialog" aria-modal="true" aria-labelledby="order-success-title">
            <div className="order-success-dialog">
              <div className="order-success-icon-ring">
                <svg viewBox="0 0 52 52" className="order-success-checkmark">
                  <circle cx="26" cy="26" r="25" fill="none" />
                  <path fill="none" d="M14.1 27.2l7.1 7.2 16.7-16.8" />
                </svg>
              </div>
              <h2 id="order-success-title">{translate("Order Placed Successfully!")}</h2>
              <p className="order-success-order-id">Order #{confirmation.id}</p>
              <div className="order-success-details">
                <div>
                  <span>{translate("Due on delivery")}</span>
                  <strong>{formatMoney(confirmation.total)}</strong>
                </div>
                <div>
                  <span>{translate("Delivery")}</span>
                  <strong>{confirmation.estimate}</strong>
                </div>
              </div>
              {userId ? <><p className="order-success-redirect-note">
                Redirecting to your orders in <strong>{countdown}</strong> second{countdown !== 1 ? "s" : ""}...
              </p>
              <div className="order-success-progress">
                <div
                  className="order-success-progress-bar"
                  style={{ width: `${((3 - countdown) / 3) * 100}%` }}
                />
              </div></> : <p>Keep your order number for support.</p>}
              <button
                className="order-success-btn"
                onClick={() => navigate(userId ? "/orders" : "/")}
              >
                {userId ? "View My Orders" : translate("Continue Shopping")}
              </button>
              <button
                className="order-success-close"
                onClick={() => navigate(userId ? "/orders" : "/")}
                aria-label="Close"
              >
                ✕
              </button>
            </div>
          </div>
        )}

        <div className="checkout-layout">
          <div className="checkout-left">
            {/* ── Login / Guest ── */}
            <section className="checkout-section-card">
              <div className="section-title"><FaShieldAlt className="section-icon" /><h2>{userId ? "Account checkout" : translate("Guest checkout")}</h2></div>
              <p className="checkout-note">
                {userId
                  ? `Checking out as ${user?.name || user?.username || "customer"}. One-click checkout is available for saved addresses.`
                  : "No login required. Enter your delivery details and choose Place COD Order to pay on delivery."}
              </p>
              {!userId && (
                <div className="checkout-mode-row">
                  <button onClick={() => navigate("/login")}>{translate("Sign in to pay online")}</button>
                </div>
              )}
              {userId && (
                <button className="one-click-btn" onClick={oneClickCheckout} disabled={placing || cartItems.length === 0}>
                  One-click Checkout
                </button>
              )}
            </section>

            {/* ── Delivery Address ── */}
            <section className="checkout-section-card">
              <div className="section-title">
                <FaMapMarkerAlt className="section-icon" />
                <h2>{translate("Delivery Address")}</h2>
                {userId && (
                  <button className="manage-addr-link" onClick={() => navigate("/addresses")}>
                    {translate("Manage Addresses")}
                  </button>
                )}
              </div>

              {addressError && <p role="alert">Saved addresses unavailable. <button onClick={loadSavedAddresses}>{translate("Retry")}</button></p>}
              {savedAddresses.length > 0 && (
                <div className="saved-address-grid">
                  {savedAddresses.map((savedAddress) => (
                    <button
                      key={savedAddress.id}
                      className={`saved-address-card${selectedAddressId === savedAddress.id ? " active" : ""}`}
                      onClick={() => handleSelectAddress(savedAddress.id)}
                    >
                      <div className="saved-addr-label-row">
                        <strong>{savedAddress.label || "Saved Address"}</strong>
                        {(savedAddress.isDefault || savedAddress.default) && (
                          <span className="saved-addr-default"><FaStar /> {translate("Default")}</span>
                        )}
                      </div>
                      <span>{savedAddress.line1}</span>
                      <small>{[savedAddress.city, savedAddress.state, savedAddress.pincode].filter(Boolean).join(", ")}</small>
                    </button>
                  ))}
                </div>
              )}

              {locationError && <p className="location-error">{locationError}</p>}

              {/* PIN serviceability badge */}
              {pinLoading && <div className="pin-checking-msg">Checking PIN serviceability…</div>}
              {!pinLoading && pinStatus && (
                <div className={`pin-status-badge ${pinStatus.serviceable ? "pin-ok" : "pin-bad"}`}>
                  {pinStatus.serviceable
                    ? `✓ PIN ${addressForm.pincode} — Delivery available`
                    : `✗ PIN ${addressForm.pincode} — Not in our delivery zone`}
                </div>
              )}

              <div className="address-form-grid">
                <input placeholder="Label (Home/Office)" value={addressForm.label} onChange={(e) => setAddressForm((prev) => ({ ...prev, label: e.target.value }))} />
                <input placeholder="Receiver name" value={addressForm.name} onChange={(e) => setAddressForm((prev) => ({ ...prev, name: e.target.value }))} />
                <input placeholder="Phone" value={addressForm.phone} onChange={(e) => setAddressForm((prev) => ({ ...prev, phone: e.target.value }))} />
                <input placeholder="Address line" value={addressForm.line1} onChange={(e) => setAddressForm((prev) => ({ ...prev, line1: e.target.value }))} />
                <input placeholder="Pincode (auto-fills city/state)" value={addressForm.pincode} maxLength={6} onChange={(e) => setAddressForm((prev) => ({ ...prev, pincode: e.target.value }))} />
                <input placeholder="City" value={addressForm.city} onChange={(e) => setAddressForm((prev) => ({ ...prev, city: e.target.value }))} />
                <input placeholder="State" value={addressForm.state} onChange={(e) => setAddressForm((prev) => ({ ...prev, state: e.target.value }))} />
              </div>

              <div className="address-actions-row">
                <button className="detect-location-btn" onClick={getUserLocation}><FaMapMarkerAlt /> Auto-fill Address</button>
                <button className="detect-location-btn" onClick={handleSaveAddress} disabled={!userId || savingAddress}><FaPlus /> {savingAddress ? "Saving..." : selectedAddressId ? "Update Address" : "Save Address"}</button>
              </div>
            </section>

            {/* ── Order Summary ── */}
            <section className="checkout-section-card">
              <div className="section-title"><FaShoppingBag className="section-icon" /><h2>{translate("Order Summary")}</h2></div>
              {loadingCart ? (
                <p className="checkout-loading">Loading your cart...</p>
              ) : cartItems.length === 0 ? (
                <div className="empty-cart-msg"><p>{translate("Your cart is empty.")}</p><button onClick={() => navigate("/")}>{translate("Browse Products")}</button></div>
              ) : (
                <ul className="checkout-item-list">
                  {cartItems.map((item) => (
                    <li key={item.id + ":" + (item.variant || "")} className="checkout-item">
                      <div className="checkout-item-img-wrap">
                        <img src={`${API_BASE}/product/${item.id}/image`} alt={item.name} onError={(e) => { e.target.src = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='80' height='80' viewBox='0 0 80 80'%3E%3Crect width='80' height='80' fill='%23e8eeff'/%3E%3Ctext x='50%25' y='50%25' dominant-baseline='middle' text-anchor='middle' fill='%234f52c8' font-size='9' font-family='sans-serif'%3ENo Image%3C/text%3E%3C/svg%3E"; }} />
                      </div>
                      <div className="checkout-item-details">
                        <h4>{item.name} {item.variant}</h4>
                        <p>Qty: {item.quantity} · Price: {formatMoney(item.price)}</p>
                      </div>
                      <div className="checkout-item-price">{formatMoney(Number(item.price) * item.quantity)}</div>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            {/* ── Delivery Options ── */}
            <section className="checkout-section-card">
              <div className="section-title"><FaTruck className="section-icon" /><h2>{translate("Delivery Options")}</h2></div>
              <div className="delivery-option-grid">
                {Object.entries(DELIVERY_OPTIONS).map(([key, option]) => (
                  <button key={key} className={deliveryOption === key ? "active" : ""} onClick={() => setDeliveryOption(key)}>
                    <strong>{option.label}</strong>
                    <span>{option.detail}</span>
                    <small>
                      {key === "standard"
                        ? (dynamicCharges.standard !== null
                            ? (dynamicCharges.standard === 0 ? "Free" : formatMoney(dynamicCharges.standard))
                            : "Free")
                        : (dynamicCharges.express !== null
                            ? formatMoney(dynamicCharges.express)
                            : formatMoney(DELIVERY_OPTIONS.express.charge))}
                    </small>
                  </button>
                ))}
              </div>
              <p className="delivery-estimate">Real-time delivery estimate: {deliveryEstimate}</p>
              {selectedDeliveryCharge !== null && addressForm.pincode.trim().length === 6 && (
                <p className="shipping-charge-note">📦 Shipping charge for PIN {addressForm.pincode}: {formatMoney(selectedDeliveryCharge)}</p>
              )}
            </section>

            {/* ── Payment Method ── */}
            <section className="checkout-section-card">
              <div className="section-title"><FaCreditCard className="section-icon" /><h2>{translate("Payment Method")}</h2></div>
              <div className="payment-method-grid">
                {PAYMENT_METHODS.map((method) => (
                  <button key={method.key} className={paymentMethod === method.key ? "active" : ""} onClick={() => setPaymentMethod(method.key)} disabled={!userId && method.key !== "cod"}>
                    {method.icon}<strong>{method.label}</strong><span>{method.detail}</span>
                  </button>
                ))}
              </div>
              {userId && <label className="save-payment-row">
                <input type="checkbox" checked={savePaymentMethod} onChange={() => setSavePaymentMethod((v) => !v)} />
                Save payment method for faster checkout
              </label>}
            </section>
          </div>

          {/* ── Price Breakdown ── */}
          <aside className="checkout-right">
            <div className="order-summary-card">
              <h2>{translate("Price Breakdown")}</h2>
              <form className="coupon-form" onSubmit={handleApplyCoupon}>
                <input placeholder="Apply coupon / promo code" value={couponCode} onChange={(e) => setCouponCode(e.target.value)} />
                <button type="submit"><FaTag /> {translate("Apply")}</button>
              </form>
              {couponMessage && <p className="coupon-message">{couponMessage}</p>}
              <div className="summary-lines">
                <div className="summary-line"><span>Subtotal ({cartItems.length} items)</span><span>{formatMoney(localSubtotal)}</span></div>
                <div className="summary-line discount-line"><span>{translate("Discount")} {appliedCoupon ? `(${appliedCoupon})` : ""}</span><span>- {formatMoney(summary.discountAmount)}</span></div>
                <div className="summary-line">
                  <span>{translate("Delivery charges")}</span>
                  <span className={selectedDeliveryCharge === 0 ? "free-delivery" : ""}>
                    {selectedDeliveryCharge === 0 ? "FREE" : formatMoney(selectedDeliveryCharge)}
                  </span>
                </div>
                <div className="summary-line total-line"><span>{translate("Final total amount")}</span><span>{formatMoney(finalTotal)}</span></div>
              </div>
              <label className="terms-row">
                <input type="checkbox" checked={acceptTerms} onChange={() => setAcceptTerms((v) => !v)} />
                I agree to terms, return policy, warranty policy, and delivery terms.
              </label>
              <button className="confirm-order-btn" onClick={handleConfirm} disabled={placing || loadingCart || cartItems.length === 0}>
                {placing ? "Placing Order..." : paymentMethod === "cod" ? translate("Place COD Order") : translate("Review Payment")}
              </button>
              <div className="secure-badges">
                <span><FaLock /> Secure payment</span>
                <span><FaShieldAlt /> Buyer protection</span>
                <span><FaCheckCircle /> {translate("Order confirmation")}</span>
              </div>
            </div>
          </aside>
        </div>
      </div>
    </div>
  );
}

export default CheckoutPopup;
