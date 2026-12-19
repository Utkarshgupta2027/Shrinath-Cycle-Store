import { translate } from "../utils/language";
import useListRequest from "../api/useListRequest";
import React, { useCallback, useEffect, useMemo, useState, useContext } from "react";
import { API_BASE_URL } from "../config";
import axios from "../api/axiosInstance";
import { Link, useNavigate } from "react-router-dom";
import {
  FaArrowLeft,
  FaCheckCircle,
  FaComments,
  FaHeart,
  FaLock,
  FaMinus,
  FaPlus,
  FaShieldAlt,
  FaShoppingBag,
  FaTag,
  FaTrash,
  FaTruck,
  FaUndoAlt,
} from "react-icons/fa";
import AppContext from "../Context/Context";
import "../styles/components/Cart.css";

const API_BASE = `${API_BASE_URL}/api`;
const DEFAULT_SUMMARY = {
  subtotal: 0,
  discountAmount: 0,
  deliveryCharges: 0,
  finalTotal: 0,
  couponCode: "",
  couponMessage: "No coupon applied.",
};

const Cart = () => {
  const navigate = useNavigate();
  const { user, cart: cartItems, fetchCart, cartError, updateQuantity, removeFromCart } = useContext(AppContext);
  const userId = user?.id;

  const { items: savedItems, status: savedStatus, retry: reloadSaved } =
    useListRequest(userId ? `${API_BASE}/wishlist/${userId}` : null);
  const [summary, setSummary] = useState(DEFAULT_SUMMARY);
  const [couponCode, setCouponCode] = useState("");
  const [appliedCoupon, setAppliedCoupon] = useState("");
  const [message, setMessage] = useState("");
  const [loadingAction, setLoadingAction] = useState("");

  const localSubtotal = useMemo(() => {
    return cartItems.reduce((sum, item) => {
      const price = Number(item.price) || 0;
      const qty = Number(item.quantity) || 0;
      return sum + price * qty;
    }, 0);
  }, [cartItems]);

  const calculateLocalSummary = useCallback((items, code = "") => {
    const subtotal = items.reduce((sum, item) => sum + (Number(item.price) || 0) * (Number(item.quantity) || 0), 0);
    const deliveryCharges = 0;
    return {
      subtotal,
      discountAmount: 0,
      deliveryCharges,
      finalTotal: Math.max(subtotal + deliveryCharges, 0),
      couponCode: "",
      couponMessage: code ? "Unable to validate coupon. Check connection." : "No coupon applied.",
    };
  }, []);

  const fetchSummary = useCallback(async (code = appliedCoupon, items = []) => {
    if (!userId) {
      const fallback = calculateLocalSummary(items, code);
      setSummary(fallback);
      return;
    }

    try {
      const res = await axios.get(`${API_BASE}/cart/summary`, {
        params: { userId, couponCode: code || "" }
      });
      setSummary(res.data);
      setAppliedCoupon(res.data.couponCode || "");
      if (code) {
        setMessage(res.data.couponMessage || "");
      }
    } catch {
      // Fallback: validate via coupon API
      try {
        if (code) {
          const subtotal = items.reduce((s, i) => s + (Number(i.price) || 0) * (Number(i.quantity) || 0), 0);
          const valRes = await axios.post(`${API_BASE}/coupon/validate`, { code, userId, subtotal });
          const v = valRes.data;
          const deliveryCharges = 0;
          setSummary({
            subtotal,
            discountAmount: v.discountAmount || 0,
            deliveryCharges,
            finalTotal: Math.max(subtotal - (v.discountAmount || 0) + deliveryCharges, 0),
            couponCode: v.appliedCode || "",
            couponMessage: v.message || "",
          });
          setAppliedCoupon(v.appliedCode || "");
          setMessage(v.message || "");
        } else {
          const fallback = calculateLocalSummary(items, code);
          setSummary(fallback);
          setAppliedCoupon("");
        }
      } catch {
        const fallback = calculateLocalSummary(items, code);
        setSummary(fallback);
        setAppliedCoupon(fallback.couponCode);
        setMessage(fallback.couponMessage);
      }
    }
  }, [appliedCoupon, calculateLocalSummary, userId]);

  useEffect(() => {
    fetchSummary(appliedCoupon, cartItems);
  }, [cartItems, fetchSummary, appliedCoupon]);

  const formatMoney = (value) => `Rs. ${Number(value || 0).toLocaleString("en-IN")}`;

  const getStockStatus = (item) => {
    const stockQuantity = Number(item.stockQuantity) || 0;

    if (!item.available || stockQuantity <= 0) {
      return { label: "Out of stock", tone: "out", detail: "Remove or save for later" };
    }

    if (stockQuantity <= 5) {
      return { label: "Low stock", tone: "low", detail: `Only ${stockQuantity} left` };
    }

    return { label: "In stock", tone: "in", detail: "Ready for dispatch" };
  };

  const handleQuantityChange = async (productId, nextQuantity, variant) => {
    if (nextQuantity < 1) return;

    try {
      setLoadingAction(`qty-${productId}`);
      const success = await updateQuantity(productId, nextQuantity, variant);
      if (!success) {
        setMessage("Could not update quantity. Check if stock is available.");
      }
    } catch (error) {
      console.error("Quantity update failed", error);
      setMessage(error.message || "Could not update quantity.");
    } finally {
      setLoadingAction("");
    }
  };

  const handleRemoveFromCart = async (productId, variant) => {
    try {
      setLoadingAction(`remove-${productId}`);
      const success = await removeFromCart(productId, variant);
      if (success) {
        setMessage("Item removed from cart.");
      } else {
        setMessage("Could not remove item from cart.");
      }
    } catch (error) {
      console.error("Backend failed to delete item:", error);
      setMessage(error.message || "Could not remove item from cart.");
    } finally {
      setLoadingAction("");
    }
  };

  const handleMoveToWishlist = async (item) => {
    if (!userId) {
      navigate("/login");
      return;
    }

    try {
      setLoadingAction(`wishlist-${item.id}`);
      await axios.post(`${API_BASE}/cart/move-to-wishlist`, null, {
        params: { userId, productId: item.id }
      });
      reloadSaved();
      await fetchCart();
      setMessage(`${item.name} moved to wishlist and saved for later.`);
    } catch (error) {
      console.error("Move to wishlist failed:", error);
      setMessage(error.response?.data || "Could not move item to wishlist.");
    } finally {
      setLoadingAction("");
    }
  };

  const handleApplyCoupon = async (e) => {
    e.preventDefault();
    await fetchSummary(couponCode, cartItems);
  };

  const handleClearCoupon = async () => {
    setCouponCode("");
    setAppliedCoupon("");
    await fetchSummary("", cartItems);
    setMessage("Coupon removed.");
  };

  const handleCheckoutClick = () => navigate("/checkout", { state: { couponCode: appliedCoupon } });

  const canCheckout = cartItems.length > 0;

  return (
    <div className="cart-page">
      <div className="cart-container">
        <button className="back-link" onClick={() => navigate("/")}>
          <FaArrowLeft /> {translate("Continue Shopping")}
        </button>

        <header className="cart-header">
          <div>
            <span className="cart-eyebrow">Checkout ready</span>
            <h1>{translate("My Cart")}</h1>
            <p>{cartItems.length} {cartItems.length === 1 ? "item" : "items"} selected for your next ride.</p>
          </div>
          <div className="cart-header-badge">
            <FaShieldAlt />
            <span>Secure cart protected</span>
          </div>
        </header>

        {message && <div className="cart-message">{message}</div>}

        {cartError ? (
          <p role="alert">Could not load the cart. <button onClick={() => fetchCart()}>{translate("Retry")}</button></p>
        ) : cartItems.length === 0 ? (
          <div className="empty-cart">
            <FaShoppingBag />
            <h2>{translate("Your cart is empty.")}</h2>
            <p>Add cycles, parts, or accessories to see them here.</p>
            <button className="checkout-btn" onClick={() => navigate("/")}>
              {translate("Browse Products")}
            </button>
          </div>
        ) : (
          <div className="cart-content">
            <section className="cart-main-card">
              <div className="cart-section-title">
                <h2>{translate("Added Products")}</h2>
                <span>{cartItems.length} products</span>
              </div>

              <ul className="cart-list">
                {cartItems.map((item) => {
                  const stock = getStockStatus(item);
                  const lineTotal = (Number(item.price) || 0) * (Number(item.quantity) || 0);

                  return (
                    <li key={item.id + ":" + (item.variant || "")} className="cart-item">
                      <Link to={`/product/${item.id}`} className="cart-item-image-wrapper">
                        <img
                          src={`${API_BASE}/product/${item.id}/image`}
                          alt={item.name}
                          className="cart-item-img"
                          onError={(e) => {
                            e.target.src = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='120' height='120' viewBox='0 0 120 120'%3E%3Crect width='120' height='120' fill='%23e8eeff'/%3E%3Ctext x='50%25' y='50%25' dominant-baseline='middle' text-anchor='middle' fill='%234f52c8' font-size='12' font-family='sans-serif'%3ENo Image%3C/text%3E%3C/svg%3E";
                          }}
                        />
                      </Link>

                      <div className="cart-item-details">
                        <span className="item-brand">{item.brand || item.category || "Shreenath Select"}</span>
                        <Link to={`/product/${item.id}`} className="item-name">{item.name} {item.variant}</Link>
                        <div className="item-meta-row">
                          <span className="item-price">Price: {formatMoney(item.price)}</span>
                          <span className={`stock-pill stock-${stock.tone}`}>{stock.label}</span>
                        </div>
                        <p className="delivery-info"><FaTruck /> Estimated delivery in 2-5 business days</p>
                        <p className="stock-detail">{stock.detail}</p>
                      </div>

                      <div className="cart-item-actions">
                        <div className="quantity-controls" aria-label={`Quantity selector for ${item.name}`}>
                          <button
                            className="qty-btn"
                            onClick={() => handleQuantityChange(item.id, item.quantity - 1, item.variant)}
                            disabled={item.quantity <= 1 || loadingAction === `qty-${item.id}`}
                          >
                            <FaMinus />
                          </button>
                          <span className="qty-value">{item.quantity}</span>
                          <button
                            className="qty-btn"
                            onClick={() => handleQuantityChange(item.id, item.quantity + 1, item.variant)}
                            disabled={item.quantity >= item.stockQuantity || loadingAction === `qty-${item.id}`}
                          >
                            <FaPlus />
                          </button>
                        </div>

                        <div className="item-total">
                          <span>{translate("Item Total")}</span>
                          <strong>{formatMoney(lineTotal)}</strong>
                        </div>

                        <div className="item-action-buttons">
                          <button className="move-btn" onClick={() => handleMoveToWishlist(item)} disabled={loadingAction === `wishlist-${item.id}`}>
                            <FaHeart /> {translate("Move to Wishlist")}
                          </button>
                          <button className="remove-btn" onClick={() => handleRemoveFromCart(item.id, item.variant)} disabled={loadingAction === `remove-${item.id}`}>
                            <FaTrash /> {translate("Remove")}
                          </button>
                        </div>
                      </div>
                    </li>
                  );
                })}
              </ul>
            </section>

            <aside className="cart-sidebar">
              <section className="coupon-card">
                <h2><FaTag /> {translate("Apply Coupon")}</h2>
                <form onSubmit={handleApplyCoupon} className="coupon-form">
                  <input
                    type="text"
                    value={couponCode}
                    onChange={(e) => setCouponCode(e.target.value)}
                    placeholder="Try RIDE10"
                  />
                  <button type="submit">{translate("Apply")}</button>
                </form>
                {appliedCoupon ? (
                  <div className="applied-coupon">
                    <span>{appliedCoupon}</span>
                    <button type="button" onClick={handleClearCoupon}>{translate("Remove")}</button>
                  </div>
                ) : (
                  <p>Use RIDE10 for 10% off above Rs. 1,000.</p>
                )}
                <strong className="discount-line">Discount: {formatMoney(summary.discountAmount)}</strong>
              </section>

              <section className="cart-summary">
                <h2>{translate("Price Summary")}</h2>
                <div className="summary-row">
                  <span>{translate("Subtotal")}</span>
                  <span>{formatMoney(summary.subtotal || localSubtotal)}</span>
                </div>
                <div className="summary-row discount-row">
                  <span>{translate("Discount amount")}</span>
                  <span>- {formatMoney(summary.discountAmount)}</span>
                </div>
                <div className="summary-row">
                  <span>{translate("Delivery charges")}</span>
                  <span>{Number(summary.deliveryCharges) === 0 ? "Free" : formatMoney(summary.deliveryCharges)}</span>
                </div>
                <div className="summary-row total-row">
                  <span>{translate("Final total")}</span>
                  <span>{formatMoney(summary.finalTotal || localSubtotal)}</span>
                </div>

                <button className="checkout-btn" onClick={handleCheckoutClick} disabled={!canCheckout}>
                  {userId ? translate("Proceed to Checkout") : translate("Checkout as Guest (COD)")}
                </button>
                <button className="continue-btn" onClick={() => navigate("/")}>
                  {translate("Continue Shopping")}
                </button>
              </section>

              <section className="trust-card">
                <div><FaLock /> {translate("Secure checkout")}</div>
                <div><FaCheckCircle /> Genuine products</div>
                <div><FaUndoAlt /> Easy return support</div>
              </section>

              <section className="support-card-cart">
                <FaComments />
                <h2>Need help?</h2>
                <p>Call our team for size, delivery, payment, or order support.</p>
                <a href="tel:+917052050415">+91 70520 50415</a>
              </section>
            </aside>
          </div>
        )}

        <section className="save-later-section">
          <div className="cart-section-title">
            <h2>{translate("Save for Later")}</h2>
            <span>{savedItems.length} saved item{savedItems.length === 1 ? "" : "s"}</span>
          </div>
          {savedStatus === "loading" ? <p>Loading wishlist...</p> : savedStatus === "error" ? (
            <p role="alert">Wishlist unavailable. <button onClick={reloadSaved}>{translate("Retry")}</button></p>
          ) : savedItems.length > 0 ? (
            <div className="saved-grid">
              {savedItems.map((item) => (
                <Link to={`/product/${item.productId}`} className="saved-card" key={item.productId}>
                  <img src={`${API_BASE}/product/${item.productId}/image`} alt={item.name} />
                  <span>{item.brand || item.category}</span>
                  <strong>{item.name}</strong>
                  <p>{formatMoney(item.price)}</p>
                </Link>
              ))}
            </div>
          ) : (
            <p className="save-empty">Move items to wishlist to keep them here for later.</p>
          )}
        </section>
      </div>
    </div>
  );
};

export default Cart;
