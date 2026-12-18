import React from 'react';
import ReactDOM from 'react-dom/client';
import 'bootstrap/dist/css/bootstrap.min.css';
import './styles/global/index.css';
import App from './App';
import reportWebVitals from './reportWebVitals';
import { syncThemeFromStorage } from './utils/theme';
import { initGA } from './utils/googleAnalytics';
import { startKeepAlive } from './utils/keepAlive';
import { preCacheData } from './utils/preCacheData';
import * as serviceWorkerRegistration from './serviceWorkerRegistration';

// Drop credentials left by older builds before rendering.
localStorage.removeItem("token");
localStorage.removeItem("refreshToken");

// Apply the saved theme immediately — before React mounts —
// so there's no flash of wrong theme on page load / refresh.
syncThemeFromStorage();

// Initialize Google Analytics 4 before React renders.
// Reads REACT_APP_GA_MEASUREMENT_ID from .env
initGA();

// Keep the Render backend alive by pinging it every 10 minutes.
// This prevents the free-tier server from spinning down due to inactivity.
startKeepAlive();

// Pre-fetch critical public API data (products, categories, brands) into
// the Service Worker cache so repeat visits load them instantly.
preCacheData();


const root = ReactDOM.createRoot(document.getElementById('root'));
root.render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);

// If you want to start measuring performance in your app, pass a function
// to log results (for example: reportWebVitals(console.log))
// or send to an analytics endpoint. Learn more: https://bit.ly/CRA-vitals
reportWebVitals();

// Register the PWA service worker (supports offline mode and installation prompt)
serviceWorkerRegistration.register();
