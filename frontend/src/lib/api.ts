/** Error returned by the backend's consistent error envelope. */
export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public details: string[] = [],
  ) {
    super(message);
  }
}

async function parse<T>(res: Response): Promise<T> {
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  const body = text ? JSON.parse(text) : undefined;
  if (!res.ok) {
    throw new ApiError(
      res.status,
      body?.code ?? "HTTP_" + res.status,
      body?.message ?? `Request failed (${res.status})`,
      body?.details ?? [],
    );
  }
  return body as T;
}

// ---------------------------------------------------------------- accounts
// The backend keeps the login in an HttpOnly session cookie that JavaScript never sees. Requests
// that change data must also echo the readable XSRF-TOKEN cookie in this header (CSRF protection).
const CSRF_COOKIE = "XSRF-TOKEN";
const CSRF_HEADER = "X-XSRF-TOKEN";
const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);

function readCsrfCookie(): string | null {
  if (typeof document === "undefined") return null;
  const match = document.cookie.split("; ").find((c) => c.startsWith(CSRF_COOKIE + "="));
  return match ? decodeURIComponent(match.slice(CSRF_COOKIE.length + 1)) : null;
}

/** The current CSRF token, fetching one first if the cookie isn't there yet (first visit, or just after login). */
async function csrfToken(forceRefresh = false): Promise<string | null> {
  const existing = forceRefresh ? null : readCsrfCookie();
  if (existing) return existing;
  try {
    const res = await fetch("/api/auth/csrf");
    if (res.ok) return ((await res.json()) as { token: string }).token;
  } catch {
    // backend down: the real request below reports it
  }
  return readCsrfCookie();
}

type UnauthorizedListener = () => void;
let onUnauthorized: UnauthorizedListener | null = null;

/** Called when the login is gone (expired or logged out elsewhere). The app sends the user to /login. */
export function setUnauthorizedListener(listener: UnauthorizedListener | null) {
  onUnauthorized = listener;
}

async function send(path: string, init: RequestInit | undefined, refreshCsrf: boolean): Promise<Response> {
  const method = (init?.method ?? "GET").toUpperCase();
  const headers = new Headers(init?.headers);
  if (!SAFE_METHODS.has(method)) {
    const token = await csrfToken(refreshCsrf);
    if (token) headers.set(CSRF_HEADER, token);
  }
  try {
    return await fetch(`/api${path}`, { ...init, headers, credentials: "same-origin" });
  } catch {
    throw new ApiError(0, "NETWORK", "Cannot reach the Checkmate AI backend. Is it running?");
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  let res = await send(path, init, false);
  if (res.status === 403) {
    // A stale CSRF token (e.g. rotated at login in another tab): fetch a fresh one and try once more.
    const body = await res.clone().json().catch(() => null);
    if (body?.code === "CSRF_INVALID") res = await send(path, init, true);
  }
  if (res.status === 401 && !path.startsWith("/auth/")) {
    onUnauthorized?.();
  }
  if (res.status === 500 || res.status === 502 || res.status === 503 || res.status === 504) {
    // Next's proxy returns non-JSON errors when the backend is down
    const clone = res.clone();
    try {
      await clone.json();
    } catch {
      throw new ApiError(res.status, "BACKEND_UNAVAILABLE", "The Checkmate AI backend is not responding.");
    }
  }
  return parse<T>(res);
}

/** Like request(), for endpoints that return a file (e.g. a PDF). Errors still come as ApiError. */
async function requestBlob(path: string, init?: RequestInit): Promise<Blob> {
  let res = await send(path, init, false);
  if (res.status === 403) {
    const body = await res.clone().json().catch(() => null);
    if (body?.code === "CSRF_INVALID") res = await send(path, init, true);
  }
  if (res.status === 401) onUnauthorized?.();
  if (!res.ok) {
    try {
      await parse(res);
    } catch (e) {
      if (e instanceof ApiError) throw e;
    }
    throw new ApiError(res.status, "BACKEND_UNAVAILABLE", "The Checkmate AI backend is not responding.");
  }
  return res.blob();
}

export const api = {
  get: <T>(path: string) => request<T>(path),
  getBlob: (path: string) => requestBlob(path),
  postBlob: (path: string, body: unknown) =>
    requestBlob(path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }),
  post: <T>(path: string, body?: unknown) =>
    request<T>(path, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    }),
  put: <T>(path: string, body: unknown) =>
    request<T>(path, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }),
  patch: <T>(path: string, body: unknown) =>
    request<T>(path, { method: "PATCH", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }),
  delete: <T>(path: string) => request<T>(path, { method: "DELETE" }),
  upload: <T>(path: string, form: FormData) => request<T>(path, { method: "POST", body: form }),
};
