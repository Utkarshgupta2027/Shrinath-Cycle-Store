import apiFetch from "./apiFetch";
import { API_BASE_URL } from "../config";

async function post(action, body) {
  const response = await apiFetch(`${API_BASE_URL}/api/payments/${action}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "application/json" },
    body: JSON.stringify(body),
  });
  if (!response.ok) {
    throw new Error(action === "create"
      ? "Unable to start payment. Check your orders before trying again."
      : "Payment is unconfirmed. Check the status before paying again.");
  }
  return response.json();
}

export async function createPayment(order) {
  let payment;
  if (order.id) {
    const response = await apiFetch(`${API_BASE_URL}/api/payments/pending/${encodeURIComponent(order.id)}`);
    if (!response.ok) throw new Error("Payment unavailable. Refresh your orders to check the latest status.");
    payment = await response.json();
    if (payment?.orderId !== order.id) throw new Error("Unexpected payment order.");
  } else {
    payment = await post("create", { order });
  }
  if (!payment?.orderId || !payment.gatewayOrderId || !Number.isFinite(payment.amount)
      || payment.amount <= 0 || payment.currency !== "INR") {
    throw new Error("Invalid payment order. Check your orders before continuing.");
  }
  return payment;
}

export async function openCheckout(payment, user) {
  if (payment.gatewayOrderId.startsWith("order_demo_")) {
    if (!payment.demoPaymentId || !payment.demoSignature) throw new Error("Incomplete demo order.");
    return { paymentId: payment.demoPaymentId, signature: payment.demoSignature };
  }
  if (!payment.keyId) throw new Error("Razorpay is unavailable.");
  if (!window.Razorpay) {
    await new Promise((resolve, reject) => {
      const script = document.createElement("script");
      script.src = "https://checkout.razorpay.com/v1/checkout.js";
      script.onload = resolve;
      script.onerror = () => {
        script.remove();
        reject(new Error("Could not load Razorpay. Please retry."));
      };
      document.head.appendChild(script);
    });
  }
  return new Promise((resolve, reject) => {
    const checkout = new window.Razorpay({
      key: payment.keyId,
      order_id: payment.gatewayOrderId,
      amount: Math.round(payment.amount * 100),
      currency: payment.currency,
      name: "Shrinath Cycle Store",
      prefill: { name: user.name, email: user.email, contact: user.phoneNumber },
      handler(response) {
        if (response.razorpay_order_id !== payment.gatewayOrderId ||
            !response.razorpay_payment_id || !response.razorpay_signature) {
          reject(new Error("Unexpected payment response. Check your orders."));
          return;
        }
        resolve({ paymentId: response.razorpay_payment_id, signature: response.razorpay_signature });
      },
      modal: { ondismiss: () => reject(new Error("Checkout closed. Your order is awaiting payment.")) },
    });
    checkout.open();
  });
}

export async function verifyPayment(payment, proof) {
  const order = await post("verify", {
    orderId: payment.orderId,
    gatewayOrderId: payment.gatewayOrderId,
    paymentId: proof.paymentId,
    signature: proof.signature,
  });
  if (order?.id !== payment.orderId || order.paymentStatus !== "PAID" || order.totalAmount !== payment.amount) {
    throw new Error("Payment is unconfirmed. Check your order status.");
  }
  return order;
}
