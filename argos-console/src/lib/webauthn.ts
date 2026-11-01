// Passkeys in the browser: the Core sends WebAuthn options with Base64URL strings, the browser wants bytes, and the
// answer goes back as Base64URL again.

/** What the Core sends before navigator.credentials.create() or .get(). */
export interface PasskeyOptions {
  challengeId: string;
  publicKey: Record<string, unknown>;
}

export interface PasskeyAttestation {
  id: string;
  attestationObject: string;
  clientDataJSON: string;
  transports: string[];
}

export interface PasskeyAssertion {
  id: string;
  authenticatorData: string;
  clientDataJSON: string;
  signature: string;
  userHandle: string | null;
}

export const passkeysSupported = () =>
  typeof window !== "undefined" && typeof window.PublicKeyCredential !== "undefined" && !!navigator.credentials;

/** The user closed the prompt, or the device had no passkey for this site. */
export const isPasskeyCancelled = (error: unknown) =>
  error instanceof DOMException && (error.name === "NotAllowedError" || error.name === "AbortError");

function bytes(value: string): Uint8Array<ArrayBuffer> {
  const base64 = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = base64 + "=".repeat((4 - (base64.length % 4)) % 4);
  const binary = atob(padded);
  const result = new Uint8Array(new ArrayBuffer(binary.length));
  for (let i = 0; i < binary.length; i++) {
    result[i] = binary.charCodeAt(i);
  }
  return result;
}

function text(buffer: ArrayBuffer | null): string {
  if (!buffer) {
    return "";
  }
  let binary = "";
  for (const byte of new Uint8Array(buffer)) {
    binary += String.fromCharCode(byte);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

type Descriptor = { type: "public-key"; id: string };

export async function createPasskey(options: PasskeyOptions): Promise<PasskeyAttestation> {
  const raw = options.publicKey as {
    challenge: string;
    user: { id: string; name: string; displayName: string };
    excludeCredentials?: Descriptor[];
  } & Record<string, unknown>;
  const publicKey = {
    ...raw,
    challenge: bytes(raw.challenge),
    user: { ...raw.user, id: bytes(raw.user.id) },
    excludeCredentials: (raw.excludeCredentials ?? []).map((c) => ({ type: c.type, id: bytes(c.id) })),
  } as unknown as PublicKeyCredentialCreationOptions;
  const credential = await navigator.credentials.create({ publicKey }) as PublicKeyCredential | null;
  if (!credential) {
    throw new DOMException("No passkey", "NotAllowedError");
  }
  const response = credential.response as AuthenticatorAttestationResponse;
  return {
    id: text(credential.rawId),
    attestationObject: text(response.attestationObject),
    clientDataJSON: text(response.clientDataJSON),
    transports: response.getTransports?.() ?? [],
  };
}

export async function getPasskey(options: PasskeyOptions): Promise<PasskeyAssertion> {
  const raw = options.publicKey as { challenge: string; allowCredentials?: Descriptor[] } & Record<string, unknown>;
  const publicKey = {
    ...raw,
    challenge: bytes(raw.challenge),
    allowCredentials: (raw.allowCredentials ?? []).map((c) => ({ type: c.type, id: bytes(c.id) })),
  } as unknown as PublicKeyCredentialRequestOptions;
  const credential = await navigator.credentials.get({ publicKey }) as PublicKeyCredential | null;
  if (!credential) {
    throw new DOMException("No passkey", "NotAllowedError");
  }
  const response = credential.response as AuthenticatorAssertionResponse;
  return {
    id: text(credential.rawId),
    authenticatorData: text(response.authenticatorData),
    clientDataJSON: text(response.clientDataJSON),
    signature: text(response.signature),
    userHandle: response.userHandle ? text(response.userHandle) : null,
  };
}

/** A passkey answer sent where an action expects a code, see ConsoleAuth.PASSKEY_PREFIX. */
export function passkeyAsCode(challengeId: string, credential: PasskeyAssertion): string {
  const json = JSON.stringify({ challengeId, credential });
  return "passkey:" + btoa(json).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
