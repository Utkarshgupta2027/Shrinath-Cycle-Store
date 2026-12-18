import axios from "axios";
import { refreshAccessToken } from "./authRefresh";
import { clearStoredAuth, getAuthHeaders, setAccessToken } from "../utils/auth";

jest.mock("axios", () => ({ post: jest.fn() }));

beforeEach(() => {
  clearStoredAuth();
  jest.clearAllMocks();
});

test("legacy browser tokens are ignored and refreshed credentials stay in memory", async () => {
  localStorage.setItem("token", "old");
  expect(getAuthHeaders()).toEqual({});
  clearStoredAuth();
  axios.post.mockResolvedValueOnce({ data: { token: "new" } });
  await Promise.all([refreshAccessToken(), refreshAccessToken()]);
  expect(axios.post).toHaveBeenCalledTimes(1);
  expect(axios.post).toHaveBeenCalledWith(expect.stringMatching(/auth\/refresh$/), null,
    expect.objectContaining({ withCredentials: true, headers: { "X-Session-Request": "1" } }));
  expect(getAuthHeaders()).toEqual({ Authorization: "Bearer new" });
  expect(localStorage.getItem("token")).toBeNull();
  expect(localStorage.getItem("refreshToken")).toBeNull();
});

test("a late refresh cannot restore a logged-out session", async () => {
  setAccessToken("previous");
  axios.post.mockResolvedValueOnce({ data: { token: "late" } });
  const pending = refreshAccessToken();
  clearStoredAuth();
  await expect(pending).rejects.toThrow();
  expect(getAuthHeaders()).toEqual({});
});
