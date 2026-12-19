import { translate } from "../utils/language";
import React, { useContext, useRef, useState } from "react";
import { Link, useLocation, useNavigate } from "react-router-dom";
import { FaArrowLeft, FaLock, FaReceipt } from "react-icons/fa";
import AppContext from "../Context/Context";
import { createPayment, openCheckout, verifyPayment } from "../api/payments";
import { downloadBlob } from "../utils/browser";
import { readStoredJson } from "../utils/auth";
import { gaTrackPurchase } from "../utils/googleAnalytics";
import { trackOrderPlaced } from "../utils/analytics";
import "../styles/components/MakePayment.css";

const money = value => Number(value).toLocaleString("en-IN", { style: "currency", currency: "INR" });

export default function MakePayment() {
  const navigate = useNavigate();
  const { state } = useLocation();
  const { user, fetchCart } = useContext(AppContext);
  const { order, cartItems = [], savePaymentMethod } = state || {};
  const [payment, setPayment] = useState(null);
  const [proof, setProof] = useState(null);
  const [confirmed, setConfirmed] = useState(null);
  const [progress, setProgress] = useState("");
  const [error, setError] = useState("");
  const busy = useRef(false);

  if (!user || !order?.items?.length || order.userId !== user.id || order.paymentMethod?.toLowerCase() === "cod") {
    return (
      <main className="payment-page">
        <section className="payment-shell payment-card">
          <h1>Checkout required</h1>
          <Link to={user ? "/cart" : "/login"}>{user ? "Return to cart" : "Sign in"}</Link>
        </section>
      </main>
    );
  }

  const demo = payment?.gatewayOrderId?.startsWith("order_demo_");
  const summary = payment?.order || order;
  const items = payment?.order?.items || cartItems;
  const total = payment?.amount ?? order.totalAmount;

  async function pay() {
    if (busy.current || confirmed) return;
    busy.current = true;
    setError("");
    let paid;
    try {
      setProgress("Preparing order...");
      const pending = payment || await createPayment(order);
      setPayment(pending);
      // Ask again before accepting a changed price or running a demo.
      if (!payment && (pending.amount !== order.totalAmount || pending.gatewayOrderId.startsWith("order_demo_"))) return;
      setProgress("Waiting for checkout...");
      const response = proof || await openCheckout(pending, user);
      setProof(response);
      setProgress("Checking payment status...");
      paid = await verifyPayment(pending, response);
      setConfirmed(paid);
    } catch (err) {
      setError(err.message || "Unable to confirm payment. Check your orders.");
      return;
    } finally {
      busy.current = false;
      setProgress("");
    }
    fetchCart();
    if (!paid.paymentGatewayOrderId?.startsWith("order_demo_") && !demo) {
      trackOrderPlaced();
      gaTrackPurchase({ orderId: paid.id, total: paid.totalAmount, items: cartItems, coupon: order.couponCode });
    }
    if (savePaymentMethod) {
      try {
        const key = `account:${user.id}:payments`;
        const methods = readStoredJson(key, []);
        if (!methods.some(method => method.id === "razorpay")) {
          localStorage.setItem(key, JSON.stringify([...methods, { id: "razorpay", label: "Razorpay", detail: "Online checkout" }]));
        }
      } catch {
        setError("Could not save your payment preference.");
      }
    }
  }

  function receipt() {
    const text = [
      "Shrinath Cycle Store", demo ? "Demo receipt" : "Payment receipt",
      `Order #${confirmed.id}`, `Payment ${confirmed.paymentId}`,
      ...items.map(item => `${item.name} x ${item.quantity}`), money(confirmed.totalAmount),
    ].join("\n");
    downloadBlob(new Blob([text], { type: "text/plain;charset=utf-8" }), `receipt-${confirmed.id}.txt`);
  }

  return (
    <main className="payment-page">
      <div className="payment-shell">
        {!payment && <button className="payment-back-link" disabled={!!progress} onClick={() => navigate(-1)}><FaArrowLeft /> {translate("Back")}</button>}
        <header className="payment-header">
          <div>
            <span className="payment-eyebrow">{payment || order.id ? `Order #${payment?.orderId || order.id}` : "Online checkout"}</span>
            <h1>{confirmed ? (demo ? "Demo completed" : translate("Payment confirmed")) : translate("Review and pay")}</h1>
            <p>{demo ? "Demo mode. No money will be transferred." : "Choose UPI, card or net banking in Razorpay Checkout."}</p>
          </div>
        </header>
        <div className="payment-layout">
          <section className="payment-main">
            <div className="payment-card">
              <h2>Order summary</h2>
              {items.map(item => (
                <p key={(item.productId || item.id) + ":" + (item.variant || "")}>{item.name} {!payment?.order?.items && item.variant} × {item.quantity} — {money(item.price * item.quantity)}</p>
              ))}
              {summary.couponCode && <p>Coupon applied — {summary.couponCode}</p>}
              {summary.discountAmount > 0 && <p>Discount — -{money(summary.discountAmount)}</p>}
              <p>Delivery — {money(summary.deliveryCharges || 0)}</p>
            </div>
            <div className="payment-card">
              <h2>{translate("Delivery details")}</h2>
              <p>{order.address}</p>
            </div>
          </section>
          <aside className="payment-sidebar payment-card">
            <div className="grand-total-row"><span>{confirmed ? "Paid" : "Total"}</span> <strong>{money(total)}</strong></div>
            {payment && total !== order.totalAmount && !confirmed && <p role="alert">The total changed. Review the updated amount before paying.</p>}
            {error && <p role="alert" className="payment-message">{error}</p>}
            {confirmed ? (
              <button className="secondary-btn" onClick={receipt}><FaReceipt /> {translate("Download receipt")}</button>
            ) : (
              <button className="pay-now-btn" disabled={!!progress} onClick={pay}>
                <FaLock /> {progress || (proof ? "Check payment status" : demo ? "Confirm demo" : "Continue to Razorpay")}
              </button>
            )}
            <Link className="secondary-btn" to="/orders">{translate("View my orders")}</Link>
          </aside>
        </div>
      </div>
    </main>
  );
}
