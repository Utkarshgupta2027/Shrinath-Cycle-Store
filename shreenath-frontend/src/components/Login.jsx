import { translate } from "../utils/language";
import apiFetch from "../api/apiFetch";
import React, { useEffect, useState, useContext } from "react";
import { API_BASE_URL } from "../config";
import { useNavigate, Link, useLocation } from "react-router-dom";
import AppContext from "../Context/Context";
import "../styles/components/auth.css";

export default function Login() {
  const [code, setCode] = useState("");
  const [challenge, setChallenge] = useState(false);
  const [identifier, setIdentifier] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [msg, setMsg] = useState("");
  const navigate = useNavigate();
  const location = useLocation();
  const { login } = useContext(AppContext);

  useEffect(() => {
    setChallenge(false);
    setCode("");
    setIdentifier("");
    setPassword("");
    setShowPassword(false);
    setMsg("");
  }, [location.key, location.state]);

  const handleLogin = async (e) => {
    e.preventDefault();
    setMsg("Logging in...");

    try {
      const res = await apiFetch(`${API_BASE_URL}/api/auth/signin`, {
        method: "POST",
        credentials: "include",
        headers: { Accept: "application/json", "Content-Type": "application/json" },
        body: JSON.stringify({
          phoneNumber: identifier.trim(),
          password,
          ...(challenge ? { code } : {}),
        }),
      });

      const data = await res.json().catch(() => ({}));

      if (data.otpRequired) {
        setChallenge(true);
        setMsg("Enter the six-digit code sent to your email.");
        return;
      }
      if (!res.ok) {
        if (res.status === 429) {
          setMsg(data.message || "Too many login attempts. Please try again later.");
        } else {
          setMsg(data.message || "Invalid credentials");
        }
        return;
      }

      const user = {
        id: data.userId,
        name: data.username,
        username: data.username,
        phoneNo: data.phoneNo,
        phoneNumber: data.phoneNo,
        email: data.email,
        role: data.role,
        verified: data.verified ?? true,
      };

      await login(user, data.token);

      setIdentifier("");
      setPassword("");
      setShowPassword(false);
      setMsg("✅ Login successful! Redirecting...");
      setTimeout(() => navigate("/"), 600);
    } catch (err) {
      console.error(err);
      setMsg("Network error");
    }
  };

  return (
    <div className="auth-page">
      <div className="auth-card">
        <h2>Welcome Back</h2>
        <p className="auth-subtitle">Login to your account</p>

        <form onSubmit={handleLogin} className="auth-form" autoComplete="off">
          <div className="input-group">
            <label>Phone Number or Email</label>
            <input
              type="text"
              name="login-identifier"
              required
              placeholder="Enter phone number or email"
              value={identifier}
              onChange={(e) => setIdentifier(e.target.value)}
              autoComplete="off"
            />
          </div>

          <div className="input-group">
            <label>Password</label>
            <div className="password-field">
              <input
                required
                name="login-password"
                type={showPassword ? "text" : "password"}
                placeholder="Enter your password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="new-password"
              />
              <button
                type="button"
                className="password-toggle-btn"
                onClick={() => setShowPassword((prev) => !prev)}
              >
                {showPassword ? "Hide" : "Show"}
              </button>
            </div>
          </div>

          {challenge && <div className="input-group">
            <label htmlFor="login-otp">Email code</label>
            <input id="login-otp" inputMode="numeric" autoComplete="one-time-code" required pattern="[0-9]{6}"
              value={code} onChange={event => setCode(event.target.value)} />
            <button type="button" onClick={() => { setCode(""); setChallenge(false); setMsg("Sign in again to request a new code."); }}>Request another code</button>
          </div>}
          <button type="submit" className="auth-submit-btn">{challenge ? translate("Verify code") : translate("Login")}</button>
        </form>

        {msg && <p className="auth-message">{msg}</p>}

        <p className="auth-switch">
          Don&apos;t have an account? <Link to="/register">Register here</Link>
        </p>
      </div>
    </div>
  );
}
