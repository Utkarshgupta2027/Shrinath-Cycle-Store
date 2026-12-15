import React from "react";
import { FaDownload, FaMobileAlt } from "react-icons/fa";
import { usePwaInstall } from "../Context/PwaInstallContext";
import "../styles/components/InstallButton.css";

const InstallButton = () => {
  const { canInstall, isInstalled, isInstalling, install } = usePwaInstall();

  // Hide button if already installed OR if native prompt is not available
  if (isInstalled || !canInstall) {
    return null;
  }

  return (
    <div className="pwa-install-wrapper">
      <button
        className={`pwa-install-btn${isInstalling ? " prompting" : ""}`}
        onClick={install}
        disabled={isInstalling}
        aria-label="Install Shrinath Cycle Store Web App"
      >
        <span className="pwa-btn-icon-wrapper">
          {isInstalling ? (
            <span className="pwa-spinner"></span>
          ) : (
            <FaDownload className="pwa-icon" />
          )}
        </span>
        <span className="pwa-btn-text">
          {isInstalling ? "Installing..." : "Install App"}
        </span>
        <span className="pwa-badge">
          <FaMobileAlt /> Mobile App
        </span>
      </button>
    </div>
  );
};

export default InstallButton;
