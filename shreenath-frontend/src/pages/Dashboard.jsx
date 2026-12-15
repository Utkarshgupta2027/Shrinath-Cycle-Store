import axios from "../api/axiosInstance";
import { API_BASE_URL } from "../config";
import { useEffect, useState } from "react";

function Dashboard() {
  const [dashboard, setDashboard] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let cancelled = false;
    axios.get(`${API_BASE_URL}/api/analytics/visitor-dashboard`)
      .then(({ data }) => {
        if (!cancelled) setDashboard(data);
      })
      .catch(() => {
        if (!cancelled) setError("Could not load visitor analytics. Please try again.");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => { cancelled = true; };
  }, []);

  const stats = dashboard ? [
    ["Unique visitors", dashboard.totalUniqueVisitors],
    ["Sessions", dashboard.totalSessions],
    ["Guest visitors", dashboard.guestVisitors],
    ["Buyer sessions", dashboard.buyerSessions],
    ["Conversion rate", dashboard.conversionRate],
    ["Registered users", dashboard.totalRegisteredUsers],
  ] : [];

  return (
    <div style={{ maxWidth: 1100, margin: "0 auto", padding: 32 }}>
      <h1>Visitor Analytics</h1>
      {loading && <p role="status">Loading visitor analytics...</p>}
      {error && <p role="alert">{error}</p>}
      {dashboard && (
        <>
          <section aria-label="Visitor summary" style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(150px, 1fr))", gap: 16, margin: "24px 0" }}>
            {stats.map(([label, value]) => (
              <article key={label} style={{ padding: 16, borderRadius: 12, background: "var(--theme-card, #111a3a)" }}>
                <div>{label}</div>
                <strong style={{ display: "block", fontSize: 24, marginTop: 8 }}>{value ?? 0}</strong>
              </article>
            ))}
          </section>
          <section aria-label="Top searches">
            <h2>Top searches</h2>
            {(dashboard.topSearchTerms || []).length === 0
              ? <p>No search activity yet.</p>
              : <ul>{dashboard.topSearchTerms.map((term) => <li key={term.query}>{term.query} ({term.count})</li>)}</ul>}
          </section>
          <section aria-label="Most ordered products">
            <h2>Most ordered products</h2>
            {(dashboard.topOrderedProducts || []).length === 0
              ? <p>No order activity yet.</p>
              : <ul>{dashboard.topOrderedProducts.map((product) => <li key={product.productId}>{product.productName} ({product.totalQuantitySold} sold)</li>)}</ul>}
          </section>
        </>
      )}
    </div>
  );
}

export default Dashboard;
