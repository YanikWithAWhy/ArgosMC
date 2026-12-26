/** A request the Core refused, or that never reached it. `message` is written for people and shown as it is. */
export class CoreError extends Error {
  constructor(readonly status: number, readonly code: string, message: string) {
    super(message);
    this.name = "CoreError";
  }
}

export const isCoreError = (error: unknown, ...codes: string[]): error is CoreError =>
  error instanceof CoreError && (codes.length === 0 || codes.includes(error.code));

/** What to tell someone about any error. */
export const explain = (error: unknown): string =>
  error instanceof Error && error.message ? error.message : "Something went wrong. Try again.";

type Method = "GET" | "POST" | "PUT" | "DELETE";

interface Extras {
  body?: unknown;
  /** Proof for actions the Core wants confirmed every time: a code, or a passkey's signature. */
  proof?: string;
}

/** The Core only answers requests with this header, so no other site can use the login cookie. */
const OWN_HEADER = { "X-Argos-Console": "1" };

async function call<T>(method: Method, path: string, { body, proof }: Extras = {}): Promise<T> {
  const headers: Record<string, string> = { ...OWN_HEADER };
  const form = body instanceof FormData;
  if (body !== undefined && !form) {
    headers["Content-Type"] = "application/json";
  }
  if (proof !== undefined) {
    headers["X-Argos-Code"] = proof;
  }
  let response: Response;
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers,
      credentials: "same-origin",
      body: body === undefined ? undefined : form ? body : JSON.stringify(body),
    });
  } catch {
    throw new CoreError(0, "unreachable", "The Argos Core does not answer. Check your connection, then try again.");
  }
  const text = await response.text();
  let answer: unknown = null;
  try {
    answer = text ? JSON.parse(text) : null;
  } catch {
    // A proxy in front of the Core answered with a page of its own.
    throw new CoreError(response.status, "unreachable", `The Argos Core cannot be reached (HTTP ${response.status}).`);
  }
  if (!response.ok) {
    const refusal = (answer ?? {}) as { code?: string; message?: string };
    if (refusal.code === undefined && response.status >= 502) {
      throw new CoreError(response.status, "unreachable", "The Argos Core does not answer. It may be starting; try again in a moment.");
    }
    throw new CoreError(response.status, refusal.code ?? "internal",
      refusal.message ?? `The Argos Core refused the request (HTTP ${response.status}).`);
  }
  return answer as T;
}

export const read = <T>(path: string) => call<T>("GET", path);
export const send = <T = void>(path: string, body: unknown = {}, proof?: string) => call<T>("POST", path, { body, proof });
export const change = <T = void>(path: string, body: unknown = {}, proof?: string) => call<T>("PUT", path, { body, proof });
export const remove = <T = void>(path: string, proof?: string) => call<T>("DELETE", path, { proof });

/** A picture comes with the Console's header like everything else, so it is fetched and not linked. */
export async function readPicture(path: string): Promise<Blob> {
  const response = await fetch(`/api${path}`, { headers: OWN_HEADER, credentials: "same-origin" });
  if (!response.ok) {
    throw new CoreError(response.status, "not_found", "This picture could not be loaded.");
  }
  return response.blob();
}

type Param = string | number | boolean | null | undefined;

/** `?a=1&b=2` from the values that are set; lists repeat their name. */
export function search(params: Record<string, Param | Param[]>): string {
  const query = new URLSearchParams();
  for (const [name, value] of Object.entries(params)) {
    for (const one of Array.isArray(value) ? value : [value]) {
      if (one !== null && one !== undefined && one !== "") {
        query.append(name, String(one));
      }
    }
  }
  const text = query.toString();
  return text ? `?${text}` : "";
}
