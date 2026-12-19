import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import AppContext from "../Context/Context";
import apiFetch from "../api/apiFetch";
import CheckoutPopup from "./CheckoutPopup";
import Cart from "./Cart";
import MakePayment from "./MakePayment";

let mockState;
const mockNavigate = jest.fn();
jest.mock("react-router-dom", () => ({
  useLocation: () => ({ state: mockState }),
  useNavigate: () => mockNavigate,
  Link: ({ children }) => <span>{children}</span>,
}), { virtual: true });
jest.mock("../api/apiFetch", () => jest.fn());
jest.mock("../api/axiosInstance", () => ({}));
jest.mock("../utils/analytics", () => ({ trackOrderPlaced: jest.fn() }));
jest.mock("../utils/googleAnalytics", () => ({ gaTrackPurchase: jest.fn(), gaTrackCheckoutStart: jest.fn() }));

const cart = [{ id: 3, name: "City bike", quantity: 1, price: 500 }];
const order = { userId: 7, items: [{ productId: 3, quantity: 1 }], totalAmount: 500, paymentMethod: "razorpay" };
const pending = { orderId: 42, amount: 500, currency: "INR", gatewayOrderId: "order_123", keyId: "test" };
const ok = data => ({ ok: true, json: async () => data });

beforeEach(() => {
  mockState = { order, cartItems: cart };
  apiFetch.mockReset();
  mockNavigate.mockReset();
  window.Razorpay = jest.fn(options => ({
    open: () => options.handler({ razorpay_order_id: "order_123", razorpay_payment_id: "pay_1", razorpay_signature: "proof" }),
  }));
});

afterEach(() => { delete window.Razorpay; });

test("guest can go from cart to COD confirmation without signing in", async () => {
  const clearCart = jest.fn();
  const guest = { user: null, cart: [{ ...cart[0], variant: "Red / M" }], clearCart };
  const { rerender } = render(<AppContext.Provider value={guest}><Cart /></AppContext.Provider>);
  fireEvent.click(screen.getByRole("button", { name: "Checkout as Guest (COD)" }));
  expect(mockNavigate).toHaveBeenCalledWith("/checkout", expect.anything());
  expect(apiFetch).not.toHaveBeenCalled();
  mockState = mockNavigate.mock.calls[0][1].state;
  apiFetch.mockResolvedValueOnce(ok({ id: 55, totalAmount: 525 }));
  rerender(<AppContext.Provider value={guest}><CheckoutPopup /></AppContext.Provider>);
  for (const [label, value] of [["Receiver name", "Test"], ["Phone", "9000012345"], ["Address line", "Main Road"],
    ["City", "City"], ["State", "State"], [/Pincode/, "123456"]]) {
    fireEvent.change(screen.getByPlaceholderText(label), { target: { value } });
  }
  fireEvent.click(screen.getByText("Place COD Order"));
  expect(await screen.findByText("Order #55")).toBeTruthy();
  expect(screen.getByText("Due on delivery")).toBeTruthy();
  expect(screen.getByText(/525/)).toBeTruthy();
  expect(apiFetch.mock.calls[0][0]).toMatch(/orders\/guest$/);
  const payload = JSON.parse(apiFetch.mock.calls[0][1].body);
  expect(payload).not.toHaveProperty("userId");
  expect(payload.paymentMethod).toBe("cod");
  expect(payload.items).toEqual([{ productId: 3, variant: "Red / M", quantity: 1 }]);
  expect(mockNavigate).toHaveBeenCalledTimes(1);
  expect(clearCart).toHaveBeenCalledTimes(1);
});

test("verification retry reuses the signed proof without a second charge", async () => {
  apiFetch.mockResolvedValueOnce(ok(pending)).mockResolvedValueOnce({ ok: false })
    .mockResolvedValueOnce(ok({ id: 42, paymentStatus: "PAID", totalAmount: 500 }));
  const fetchCart = jest.fn();
  render(<AppContext.Provider value={{ user: { id: 7 }, fetchCart }}><MakePayment /></AppContext.Provider>);
  fireEvent.click(screen.getByText("Continue to Razorpay"));
  const retry = await screen.findByText("Check payment status");
  expect(fetchCart).not.toHaveBeenCalled();
  expect(screen.queryByText("Payment confirmed")).toBeNull();
  fireEvent.click(retry);
  expect(await screen.findByText("Payment confirmed")).toBeTruthy();
  expect(fetchCart).toHaveBeenCalledTimes(1);
  expect(window.Razorpay).toHaveBeenCalledTimes(1);
  expect(window.Razorpay.mock.calls[0][0].amount).toBe(50000);
  expect(JSON.parse(apiFetch.mock.calls[2][1].body)).toEqual({
    orderId: 42, gatewayOrderId: "order_123", paymentId: "pay_1", signature: "proof",
  });
});

test("changed server price requires another click before opening checkout", async () => {
  apiFetch.mockResolvedValueOnce(ok({ ...pending, amount: 550 }));
  render(<AppContext.Provider value={{ user: { id: 7 } }}><MakePayment /></AppContext.Provider>);
  fireEvent.click(screen.getByText("Continue to Razorpay"));
  expect(await screen.findByText(/total changed/)).toBeTruthy();
  expect(window.Razorpay).not.toHaveBeenCalled();
});

test("missing checkout state cannot confirm or clear a cart", () => {
  mockState = null;
  render(<AppContext.Provider value={{ user: { id: 7 } }}><MakePayment /></AppContext.Provider>);
  expect(screen.getByText("Checkout required")).toBeTruthy();
  expect(apiFetch).not.toHaveBeenCalled();
});

test("resuming an order reuses the existing gateway order", async () => {
  mockState = { order: { ...order, id: 42 } };
  apiFetch.mockResolvedValueOnce(ok(pending))
    .mockResolvedValueOnce(ok({ id: 42, paymentStatus: "PAID", totalAmount: 500 }));
  render(<AppContext.Provider value={{ user: { id: 7 }, fetchCart: jest.fn() }}><MakePayment /></AppContext.Provider>);
  fireEvent.click(screen.getByText("Continue to Razorpay"));
  expect(await screen.findByText("Payment confirmed")).toBeTruthy();
  expect(apiFetch.mock.calls[0][0]).toMatch(/payments\/pending\/42$/);
  expect(window.Razorpay.mock.calls[0][0].order_id).toBe("order_123");
});
