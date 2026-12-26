import { read, send } from "./http";
import type { Me, Passkey } from "./contract";

// The browser's side of WebAuthn. The Core sends and takes everything binary as Base64URL without padding.

interface Challenge<T> {
  challengeId: string;
  publicKey: T;
}

interface Descriptor {
  type: "public-key";
  id: string;
}

type CreationJson = Omit<PublicKeyCredentialCreationOptions, "challenge" | "user" | "excludeCredentials"> & {
  challenge: string;
  user: { id: string; name: string; displayName: string };
  excludeCredentials: Descriptor[];
};

type RequestJson = Omit<PublicKeyCredentialRequestOptions, "challenge" | "allowCredentials"> & {
  challenge: string;
  allowCredentials: Descriptor[];
};

/** Passkeys only exist on https pages and on localhost. */
export const passkeysWork = typeof PublicKeyCredential !== "undefined" && window.isSecureContext;

function bytes(text: string): Uint8Array<ArrayBuffer> {
  const plain = atob(text.replace(/-/g, "+").replace(/_/g, "/"));
  const out = new Uint8Array(plain.length);
  for (let i = 0; i < plain.length; i++) {
    out[i] = plain.charCodeAt(i);
  }
  return out;
}

function base64url(value: ArrayBuffer | Uint8Array): string {
  let plain = "";
  for (const byte of value instanceof Uint8Array ? value : new Uint8Array(value)) {
    plain += String.fromCharCode(byte);
  }
  return btoa(plain).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

const descriptors = (list: Descriptor[]) => list.map(({ type, id }) => ({ type, id: bytes(id) }));

/** The browser reports "cancelled", "timed out" and "no passkey here" all as the same error. */
function readable(error: unknown): Error {
  if (error instanceof DOMException) {
    if (error.name === "NotAllowedError") {
      return new Error("No passkey was used. Try again, or use a code instead.");
    }
    if (error.name === "InvalidStateError") {
      return new Error("This device already has a passkey for your account.");
    }
    return new Error("The browser could not use a passkey here. Use a code instead.");
  }
  return error instanceof Error ? error : new Error("The passkey could not be used.");
}

async function sign({ challengeId, publicKey }: Challenge<RequestJson>) {
  let credential: PublicKeyCredential;
  try {
    credential = await navigator.credentials.get({
      publicKey: {
        ...publicKey,
        challenge: bytes(publicKey.challenge),
        allowCredentials: descriptors(publicKey.allowCredentials),
      },
    }) as PublicKeyCredential;
  } catch (error) {
    throw readable(error);
  }
  const answer = credential.response as AuthenticatorAssertionResponse;
  return {
    challengeId,
    credential: {
      id: credential.id,
      authenticatorData: base64url(answer.authenticatorData),
      clientDataJSON: base64url(answer.clientDataJSON),
      signature: base64url(answer.signature),
      userHandle: answer.userHandle ? base64url(answer.userHandle) : null,
    },
  };
}

export async function signInWithPasskey(): Promise<Me> {
  return send<Me>("/auth/passkey", await sign(await send("/auth/passkey/options")));
}

/** Confirms for the next minutes that it is really the user. */
export async function stepUpWithPasskey(): Promise<Me> {
  return send<Me>("/auth/step-up/passkey", await sign(await send("/auth/step-up/passkey/options")));
}

/** Proof for one single request, to go where a code would. */
export async function passkeyProof(): Promise<string> {
  const signed = await sign(await send("/auth/step-up/passkey/options"));
  return "passkey:" + base64url(new TextEncoder().encode(JSON.stringify(signed)));
}

export async function addPasskey(name: string): Promise<Passkey[]> {
  const { challengeId, publicKey } = await send<Challenge<CreationJson>>("/account/passkeys/options");
  let credential: PublicKeyCredential;
  try {
    credential = await navigator.credentials.create({
      publicKey: {
        ...publicKey,
        challenge: bytes(publicKey.challenge),
        user: { ...publicKey.user, id: bytes(publicKey.user.id) },
        excludeCredentials: descriptors(publicKey.excludeCredentials),
      },
    }) as PublicKeyCredential;
  } catch (error) {
    throw readable(error);
  }
  const answer = credential.response as AuthenticatorAttestationResponse;
  return send<Passkey[]>("/account/passkeys", {
    challengeId,
    name,
    credential: {
      id: credential.id,
      attestationObject: base64url(answer.attestationObject),
      clientDataJSON: base64url(answer.clientDataJSON),
      transports: answer.getTransports(),
    },
  });
}

export const passkeys = () => read<Passkey[]>("/account/passkeys");
