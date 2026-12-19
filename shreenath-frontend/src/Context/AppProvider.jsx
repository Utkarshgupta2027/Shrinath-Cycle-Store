import { applyPreferences, legacyPreferences, removeImportedPreferences } from "../utils/preferences";
import { setAccountTheme } from "../utils/theme";
import { refreshAccessToken } from "../api/authRefresh";
import { endSession } from "../api/axiosInstance";
import apiFetch from "../api/apiFetch";
import React, { useState, useEffect, useCallback } from "react";
import { API_BASE_URL } from "../config";
import AppContext from "./Context";
import { getStoredUser, setStoredUser, clearStoredAuth, setAccessToken, normalizeStoredUser } from "../utils/auth";

const AppProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [loadedFor, setLoadedFor] = useState(null);
  const [restoreFailed, setRestoreFailed] = useState(false);
  const [restoring, setRestoring] = useState(() => Boolean(getStoredUser()));

  // ── Sync guest cart init (avoids empty-cart flash on page load) ──────────────
  const getGuestCart = () => {
    try {
      const stored = localStorage.getItem("guest_cart");
      if (!stored) return [];
      const parsed = JSON.parse(stored);
      // Ensure each item has the fields Cart.jsx expects
      return Array.isArray(parsed)
        ? parsed.map(item => ({
            ...item,
            available: item.available !== false, // treat missing as true
            stockQuantity: item.stockQuantity ?? item.quantity ?? 0,
            quantity: item.quantity ?? 1,
          }))
        : [];
    } catch {
      return [];
    }
  };

  const saveGuestCart = (items) => {
    localStorage.setItem("guest_cart", JSON.stringify(items));
  };

  // Synchronously init cart so guest users never see a flash of empty cart
  const initCart = () => {
    const storedUser = getStoredUser();
    if (storedUser?.id) return []; // logged-in user: backend will populate via fetchCart
    return getGuestCart();
  };

  const [cart, setCart] = useState(initCart);
  const [cartCount, setCartCount] = useState(() => {
    const initial = initCart();
    return initial.reduce((acc, item) => acc + (item.quantity || 1), 0);
  });

  const [cartError, setCartError] = useState(false);
  const cartRequest = React.useRef(0);

  // Fetch cart
  const fetchCart = useCallback(async (currentUserId = user?.id) => {
    const request = ++cartRequest.current;
    setCartError(false);
    if (!currentUserId) {
      const guestItems = getGuestCart();
      setCart(guestItems);
      setCartCount(guestItems.reduce((acc, item) => acc + (item.quantity || 1), 0));
      return;
    }

    try {
      const response = await apiFetch(`${API_BASE_URL}/api/cart/users/${currentUserId}`);
      if (!response.ok) throw new Error("Cart unavailable");
      const data = await response.json();
      if (request === cartRequest.current) {
        if (data?.items) {
          const normalized = data.items.map(item => ({
            ...item.product,
            variant: item.variant ?? undefined,
            stockQuantity: item.variant ? item.product.variants?.[item.variant] ?? 0 : item.product?.quantity ?? 0,
            quantity: item.quantity,
            cartItemId: item.id
          }));
          setCart(normalized);
          setCartCount(data.items.reduce((acc, item) => acc + (item.quantity || 1), 0));
        } else {
          setCart([]);
          setCartCount(0);
        }
      }
    } catch (err) {
      if (request === cartRequest.current) setCartError(true);
    }
  }, [user?.id]);

  useEffect(() => {
    if (!user?.id) return;
    const controller = new AbortController();
    const legacy = legacyPreferences(user.id);
    const timeout = setTimeout(() => controller.abort(), 10000);
    let cancelled = false;
    const migrate = Object.keys(legacy).length > 0;
    apiFetch(`${API_BASE_URL}/api/auth/me/preferences${migrate ? "/import" : ""}`, {
      signal: controller.signal,
      ...(migrate ? { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(legacy) } : {}),
    })
      .then(response => { if (!response.ok) throw new Error("Preferences unavailable"); return response.json(); })
      .then(data => {
        if (data && !controller.signal.aborted) {
          setAccountTheme(user.id, data.theme);
          applyPreferences(data);
          if (migrate) removeImportedPreferences(user.id, legacy);
        }
      })
      .catch(() => { if (!cancelled) applyPreferences({ personalizedOffers: false }); })
      .finally(() => {
        clearTimeout(timeout);
        if (!cancelled) setLoadedFor(user.id);
      });
    return () => { cancelled = true; controller.abort(); };
  }, [user?.id]);

  // Initial cart load and user synchronization
  useEffect(() => {
    if (!restoring) fetchCart();
  }, [fetchCart, restoring]);

  // Merge guest cart to backend after login
  const mergeCart = async (userId) => {
    const guestItems = getGuestCart();
    if (guestItems.length > 0) {
      const remaining = [];
      for (const item of guestItems) {
        try {
          const params = new URLSearchParams({
            userId: String(userId),
            productId: String(item.id),
            ...(item.variant && { variant: item.variant }),
            quantity: String(item.quantity)
          });
          const response = await apiFetch(`${API_BASE_URL}/api/cart/add?${params}`, {
            method: "POST"
          });
          if (!response.ok) remaining.push(item);
        } catch {
          remaining.push(item);
        }
      }
      if (remaining.length) saveGuestCart(remaining);
      else localStorage.removeItem("guest_cart");
    }
    await fetchCart(userId);
  };

  const login = async (userData, token) => {
    setStoredUser(userData);
    localStorage.setItem("userId", String(userData.id));
    setAccessToken(token);
    setUser(userData);
    await mergeCart(userData.id);
  };

  const logout = useCallback(async () => {
    setLoadedFor(null);
    setAccountTheme(null);
    applyPreferences({});
    clearStoredAuth();
    setUser(null);
    setCart([]);
    setCartCount(0);
    try {
      await endSession();
    } catch {
      console.warn("Server logout failed. The refresh cookie may still be valid.");
    }
  }, []);

  // Cached profile data is only a hint to restore a session.
  useEffect(() => {
    if (!restoring) return;
    let cancelled = false;
    const restore = async () => {
      try {
        await refreshAccessToken();
        if (cancelled) return;
        const response = await apiFetch(`${API_BASE_URL}/api/auth/me`, { headers: { Accept: "application/json" } });
        if (!response.ok) throw Object.assign(new Error("Session verification failed"), { status: response.status });
        const profile = normalizeStoredUser(await response.json());
        if (cancelled) return;
        setStoredUser(profile);
        localStorage.setItem("userId", String(profile.id));
        setUser(profile);
      } catch (err) {
        if (cancelled) return;
        if ([401, 403].includes(err.response?.status || err.status)) clearStoredAuth();
        else setRestoreFailed(true);
      } finally {
        if (!cancelled) setRestoring(false);
      }
    };
    restore();
    return () => { cancelled = true; };
  }, [restoring]);

  const addToCart = async (product, quantity = 1) => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id),
          productId: String(product.id),
          ...(product.variant && { variant: product.variant }),
          quantity: String(quantity)
        });
        const response = await apiFetch(`${API_BASE_URL}/api/cart/add?${params}`, {
          method: "POST"
        });
        if (response.ok) {
          await fetchCart(user.id);
          return true;
        } else {
          const errMsg = await response.text();
          throw new Error(errMsg || "Failed to add to cart.");
        }
      } catch (err) {
        console.error(err);
        throw err;
      }
    } else {
      // Guest add — store explicit fields so Cart.jsx can always read them correctly
      const guestItems = getGuestCart();
      const exists = guestItems.find(item => item.id === product.id && item.variant === product.variant);
      let updated;
      if ((exists?.quantity || 0) + quantity > product.quantity) throw new Error("Insufficient stock");
      if (exists) {
        updated = guestItems.map(item =>
          item.id === product.id && item.variant === product.variant ? { ...item, quantity: item.quantity + quantity } : item
        );
      } else {
        // Explicitly save all fields Cart.jsx needs
        const guestItem = {
          ...product,
          quantity,                                    // cart quantity (e.g. 1)
          stockQuantity: product.quantity ?? 0,        // stock level from API
          available: product.available !== false,      // default true if missing
        };
        updated = [...guestItems, guestItem];
      }
      saveGuestCart(updated);
      // Re-read through getGuestCart() to apply normalisation
      const normalized = getGuestCart();
      setCart(normalized);
      setCartCount(normalized.reduce((acc, item) => acc + (item.quantity || 1), 0));
      return true;
    }
  };

  const updateQuantity = async (productId, quantity, variant) => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id),
          ...(variant && { variant }),
          productId: String(productId),
          quantity: String(quantity)
        });
        const response = await apiFetch(`${API_BASE_URL}/api/cart/update?${params}`, {
          method: "PUT"
        });
        if (response.ok) {
          await fetchCart(user.id);
          return true;
        } else {
          const errMsg = await response.text();
          throw new Error(errMsg || "Failed to update quantity.");
        }
      } catch (err) {
        console.error(err);
        throw err;
      }
    } else {
      const guestItems = getGuestCart();
      let updated;
      if (quantity <= 0) {
        updated = guestItems.filter(item => item.id !== productId || item.variant !== variant);
      } else {
        updated = guestItems.map(item =>
          item.id === productId && item.variant === variant ? { ...item, quantity } : item
        );
      }
      saveGuestCart(updated);
      const normalized = getGuestCart();
      setCart(normalized);
      setCartCount(normalized.reduce((acc, item) => acc + (item.quantity || 1), 0));
      return true;
    }
  };

  const removeFromCart = async (productId, variant) => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id),
          ...(variant && { variant }),
          productId: String(productId)
        });
        const response = await apiFetch(`${API_BASE_URL}/api/cart/remove?${params}`, {
          method: "DELETE"
        });
        if (response.ok) {
          await fetchCart(user.id);
          return true;
        } else {
          const errMsg = await response.text();
          throw new Error(errMsg || "Failed to remove item.");
        }
      } catch (err) {
        console.error(err);
        throw err;
      }
    } else {
      const guestItems = getGuestCart();
      const updated = guestItems.filter(item => item.id !== productId || item.variant !== variant);
      saveGuestCart(updated);
      const normalized = getGuestCart();
      setCart(normalized);
      setCartCount(normalized.reduce((acc, item) => acc + (item.quantity || 1), 0));
      return true;
    }
  };

  const clearCart = async () => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id)
        });
        const response = await apiFetch(`${API_BASE_URL}/api/cart/clear?${params}`, {
          method: "DELETE"
        });
        if (response.ok) {
          await fetchCart(user.id);
          return true;
        }
      } catch (err) {
        console.error(err);
      }
      return false;
    } else {
      localStorage.removeItem("guest_cart");
      setCart([]);
      setCartCount(0);
      return true;
    }
  };

  if (restoreFailed) return (
    <div role="alert">Could not reconnect.
      <button onClick={() => { setRestoreFailed(false); setRestoring(true); }}>Retry</button>
    </div>
  );
  if (restoring || (user?.id && loadedFor !== user.id)) return <div role="status">Checking session...</div>;

  return (
    <AppContext.Provider
      value={{
        user,
        updateUser: setUser,
        cart,
        cartCount,
        cartError,
        fetchCart,
        addToCart,
        updateQuantity,
        removeFromCart,
        clearCart,
        login,
        logout,
      }}
    >
      {children}
    </AppContext.Provider>
  );
};

export default AppProvider;
