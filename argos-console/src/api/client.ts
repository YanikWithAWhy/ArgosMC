/** A refused or failed request, with the Core's error code and its English explanation. */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

type Method = "GET" | "POST" | "PUT" | "DELETE";

/**
 * Calls the Core. Every request carries the Console's header, which the Core requires so that other sites
 * cannot send requests with the login cookie.
 *
 * @param code a code from the authenticator app, for actions the Core confirms with a code every time
 */
export async function api<T>(method: Method, path: string, body?: unknown, code?: string): Promise<T> {
  return send<T>(path, {
    method,
    headers: {
      ...(body === undefined ? {} : { "Content-Type": "application/json" }),
      ...(code === undefined ? {} : { "X-Argos-Code": code }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

/** Sends a file, such as a screenshot, as form data; the browser sets the content type with its boundary. */
export const upload = <T>(path: string, form: FormData) => send<T>(path, { method: "POST", body: form });

async function send<T>(path: string, init: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`/api${path}`, {
      ...init,
      credentials: "same-origin",
      headers: { "X-Argos-Console": "1", ...(init.headers as Record<string, string> | undefined) },
    });
  } catch {
    throw new ApiError(0, "unavailable", "The Argos Core cannot be reached. Check your connection.");
  }
  const text = await response.text();
  const data: unknown = text ? JSON.parse(text) : null;
  if (!response.ok) {
    const error = (data ?? {}) as { code?: string; message?: string };
    throw new ApiError(response.status, error.code ?? "internal", error.message ?? `Request failed (${response.status})`);
  }
  return data as T;
}

export const get = <T>(path: string) => api<T>("GET", path);
export const post = <T>(path: string, body?: unknown, code?: string) => api<T>("POST", path, body ?? {}, code);
export const put = <T>(path: string, body: unknown, code?: string) => api<T>("PUT", path, body, code);
export const del = <T>(path: string, code?: string) => api<T>("DELETE", path, undefined, code);

export function isApiError(error: unknown, code?: string): error is ApiError {
  return error instanceof ApiError && (code === undefined || error.code === code);
}

/** Builds a query string, leaving out empty values. */
export function query(params: Record<string, string | number | null | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== null && value !== undefined && value !== "") {
      search.set(key, String(value));
    }
  }
  const text = search.toString();
  return text ? `?${text}` : "";
}
