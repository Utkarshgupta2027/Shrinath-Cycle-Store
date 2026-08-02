import React, { useState, useEffect, useCallback } from "react";
import { API_BASE_URL } from "../config";
import AppContext from "./Context";
import { getStoredUser, setStoredUser, clearStoredAuth } from "../utils/auth";

const AppProvider = ({ children }) => {
  const [user, setUser] = useState(getStoredUser());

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

  // Fetch cart
  const fetchCart = useCallback(async (currentUserId = user?.id) => {
    if (!currentUserId) {
      const guestItems = getGuestCart();
      setCart(guestItems);
      setCartCount(guestItems.reduce((acc, item) => acc + (item.quantity || 1), 0));
      return;
    }

    try {
      const response = await fetch(`${API_BASE_URL}/api/cart/users/${currentUserId}`, {
        headers: {
          Authorization: `Bearer ${localStorage.getItem("token")}`
        }
      });
      if (response.ok) {
        const data = await response.json();
        if (data?.items) {
          const normalized = data.items.map(item => ({
            ...item.product,
            stockQuantity: item.product?.quantity ?? 0,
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
      console.error("Failed to fetch cart from server", err);
    }
  }, [user?.id]);

  // Initial cart load and user synchronization
  useEffect(() => {
    fetchCart();
  }, [fetchCart]);

  // Merge guest cart to backend after login
  const mergeCart = async (userId, token) => {
    const guestItems = getGuestCart();
    if (guestItems.length > 0) {
      for (const item of guestItems) {
        try {
          const params = new URLSearchParams({
            userId: String(userId),
            productId: String(item.id),
            quantity: String(item.quantity)
          });
          await fetch(`${API_BASE_URL}/api/cart/add?${params}`, {
            method: "POST",
            headers: {
              Authorization: `Bearer ${token}`
            }
          });
        } catch (err) {
          console.error("Failed to merge item to database cart", err);
        }
      }
      localStorage.removeItem("guest_cart");
    }
    await fetchCart(userId);
  };

  const login = async (userData, token) => {
    setStoredUser(userData);
    localStorage.setItem("userId", String(userData.id));
    localStorage.setItem("token", token);
    setUser(userData);
    await mergeCart(userData.id, token);
  };

  const logout = useCallback(() => {
    clearStoredAuth();
    setUser(null);
    setCart([]);
    setCartCount(0);
  }, []);

  // Verify user token and role with backend on mount.
  // If the access token is expired (401), silently attempt a refresh before
  // giving up, so users with a valid refresh token stay logged in.
  useEffect(() => {
    const token = localStorage.getItem("token");
    if (!token) return;

    const fetchUserData = async (accessToken) => {
      const response = await fetch(`${API_BASE_URL}/api/auth/me`, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (!response.ok) throw Object.assign(new Error("auth"), { status: response.status });
      const data = await response.json();
      return {
        id: data.id,
        name: data.name,
        username: data.name,
        phoneNo: data.phoneNumber,
        phoneNumber: data.phoneNumber,
        email: data.email,
        role: data.role,
        verified: data.verified,
      };
    };

    const tryRefreshToken = async () => {
      const refreshToken = localStorage.getItem("refreshToken");
      if (!refreshToken) return null;
      try {
        const res = await fetch(`${API_BASE_URL}/api/auth/refresh`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ refreshToken }),
        });
        if (!res.ok) return null;
        const data = await res.json();
        if (data.token) {
          localStorage.setItem("token", data.token);
          return data.token;
        }
      } catch (_) {
        // Network error — fall through to logout
      }
      return null;
    };

    const verifyUser = async () => {
      try {
        const normalized = await fetchUserData(token);
        setUser(normalized);
        setStoredUser(normalized);
      } catch (err) {
        if (err.status === 401 || err.status === 403) {
          // Access token expired — try to refresh silently
          const newToken = await tryRefreshToken();
          if (newToken) {
            try {
              const normalized = await fetchUserData(newToken);
              setUser(normalized);
              setStoredUser(normalized);
            } catch (_) {
              logout();
            }
          } else {
            logout();
          }
        } else {
          console.error("Failed to verify user token", err);
        }
      }
    };

    verifyUser();
  }, [logout]);

  const addToCart = async (product, quantity = 1) => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id),
          productId: String(product.id),
          quantity: String(quantity)
        });
        const response = await fetch(`${API_BASE_URL}/api/cart/add?${params}`, {
          method: "POST",
          headers: {
            Authorization: `Bearer ${localStorage.getItem("token")}`
          }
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
      const exists = guestItems.find(item => item.id === product.id);
      let updated;
      if (exists) {
        updated = guestItems.map(item =>
          item.id === product.id ? { ...item, quantity: item.quantity + quantity } : item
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

  const updateQuantity = async (productId, quantity) => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id),
          productId: String(productId),
          quantity: String(quantity)
        });
        const response = await fetch(`${API_BASE_URL}/api/cart/update?${params}`, {
          method: "PUT",
          headers: {
            Authorization: `Bearer ${localStorage.getItem("token")}`
          }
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
        updated = guestItems.filter(item => item.id !== productId);
      } else {
        updated = guestItems.map(item =>
          item.id === productId ? { ...item, quantity } : item
        );
      }
      saveGuestCart(updated);
      const normalized = getGuestCart();
      setCart(normalized);
      setCartCount(normalized.reduce((acc, item) => acc + (item.quantity || 1), 0));
      return true;
    }
  };

  const removeFromCart = async (productId) => {
    if (user?.id) {
      try {
        const params = new URLSearchParams({
          userId: String(user.id),
          productId: String(productId)
        });
        const response = await fetch(`${API_BASE_URL}/api/cart/remove?${params}`, {
          method: "DELETE",
          headers: {
            Authorization: `Bearer ${localStorage.getItem("token")}`
          }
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
      const updated = guestItems.filter(item => item.id !== productId);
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
        const response = await fetch(`${API_BASE_URL}/api/cart/clear?${params}`, {
          method: "DELETE",
          headers: {
            Authorization: `Bearer ${localStorage.getItem("token")}`
          }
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

  return (
    <AppContext.Provider
      value={{
        user,
        cart,
        cartCount,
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
