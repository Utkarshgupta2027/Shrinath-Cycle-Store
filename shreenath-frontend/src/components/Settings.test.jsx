import React from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import AppContext from "../Context/Context";
import api from "../api/axiosInstance";
import Settings from "./Settings";

jest.mock("react-router-dom", () => ({ useNavigate: () => jest.fn() }), { virtual: true });
jest.mock("../api/settings", () => ({}));
jest.mock("../api/axiosInstance", () => ({ get: jest.fn(), patch: jest.fn(), delete: jest.fn() }));

test("settings use server activity and only show confirmed preference changes", async () => {
  localStorage.setItem("settingsCenter:7", JSON.stringify({ language: "Gujarati" }));
  api.get.mockResolvedValueOnce({ data: {
    preferences: { language: "Hindi" },
    devices: [{ id: "other", name: "Other device", current: false }],
    loginHistory: [{ id: "entry", device: "Login browser", time: "2026-01-01T10:00:00Z" }],
  } });
  render(<AppContext.Provider value={{ user: { id: 7, name: "Test" } }}><Settings /></AppContext.Provider>);
  expect(await screen.findByText("Login browser")).toBeTruthy();
  const language = screen.getByRole("combobox", { name: "Language" });
  expect(language.value).toBe("Hindi");
  api.patch.mockRejectedValueOnce(new Error("offline"));
  fireEvent.change(language, { target: { value: "English" } });
  expect(await screen.findByText(/Could not save your preference/)).toBeTruthy();
  expect(language.value).toBe("Hindi");
  api.patch.mockResolvedValueOnce({ data: { language: "English" } });
  fireEvent.change(language, { target: { value: "English" } });
  expect(await screen.findByText("Language updated.")).toBeTruthy();
  expect(language.value).toBe("English");
  expect(api.patch).toHaveBeenCalledWith(expect.stringMatching(/me\/settings$/), { language: "English" });
  api.delete.mockResolvedValueOnce({});
  fireEvent.click(screen.getByText("Sign out"));
  expect(await screen.findByText("Device signed out.")).toBeTruthy();
  expect(screen.queryByText("Other device")).toBeNull();
  expect(screen.getByText("Login browser")).toBeTruthy();
});
