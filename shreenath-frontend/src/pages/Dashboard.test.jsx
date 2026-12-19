import { render, screen } from "@testing-library/react";
import api from "../api/axiosInstance";
import Dashboard from "./Dashboard";

jest.mock("../api/axiosInstance", () => ({ get: jest.fn() }));
jest.mock("../config", () => ({ API_BASE_URL: "https://store.example" }));

test("dashboard loads visitor analytics and shows search and order activity", async () => {
  api.get.mockResolvedValueOnce({ data: {
    totalUniqueVisitors: 42,
    conversionRate: "12.5%",
    topSearchTerms: [{ query: "road bike", count: 8 }],
    topOrderedProducts: [{ productId: 1, productName: "City Rider", totalQuantitySold: 3 }],
  } });
  render(<Dashboard />);
  expect(api.get).toHaveBeenCalledWith("https://store.example/api/analytics/visitor-dashboard");
  expect(await screen.findByText("road bike (8)")).toBeTruthy();
  expect(screen.getByText("City Rider (3 sold)")).toBeTruthy();
  expect(screen.getByText("12.5%")).toBeTruthy();
  expect(screen.getByText("42")).toBeTruthy();
});

test("dashboard distinguishes request failure from empty activity", async () => {
  api.get.mockRejectedValueOnce(new Error("offline"));
  render(<Dashboard />);
  expect(await screen.findByRole("alert")).toBeTruthy();
  expect(screen.queryByText("No search activity yet.")).toBeNull();
});
