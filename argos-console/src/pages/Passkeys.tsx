import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Fingerprint, Trash2 } from "lucide-react";
import { useState, type FormEvent } from "react";
import { del, get, post } from "../api/client";
import { createPasskey, isPasskeyCancelled, passkeysSupported, type PasskeyOptions } from "../lib/webauthn";
import { isStepUpCancelled, useStepUp } from "../session/stepUp";
import { ErrorNote, Loading, Section, When } from "../ui/bits";
import { Button } from "../ui/Button";
import { Field, Input } from "../ui/Field";

interface StoredPasskey {
  id: number;
  name: string;
  createdAt: string;
  lastUsedAt: string | null;
}

const KEY = ["account", "passkeys"] as const;

/** The account's passkeys: each logs in and confirms actions with the device's fingerprint, face or PIN. */
export function Passkeys() {
  const client = useQueryClient();
  const guarded = useStepUp();
  const list = useQuery({ queryKey: KEY, queryFn: () => get<StoredPasskey[]>("/account/passkeys") });
  const [name, setName] = useState("");
  const add = useMutation({
    mutationFn: async () => {
      const options = await guarded(() => post<PasskeyOptions>("/account/passkeys/options"));
      const credential = await createPasskey(options);
      return guarded(() => post<StoredPasskey[]>("/account/passkeys", {
        challengeId: options.challengeId, name: name.trim() || defaultName(), credential,
      }));
    },
    onSuccess: (updated) => {
      client.setQueryData(KEY, updated);
      setName("");
    },
  });
  const remove = useMutation({
    mutationFn: (id: number) => guarded(() => del<StoredPasskey[]>(`/account/passkeys/${id}`)),
    onSuccess: (updated) => client.setQueryData(KEY, updated),
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    add.mutate();
  }

  const shownError = [add.error, remove.error].find((error) => error && !isStepUpCancelled(error)
    && !isPasskeyCancelled(error));
  return (
    <Section title="Passkeys" id="passkeys">
      <p className="max-w-[64ch] text-ink-2">
        A passkey logs you in with your device’s fingerprint, face or PIN instead of a password and code, and confirms
        sensitive actions the same way. The key stays on your device. Argos only stores its public part.
      </p>
      {list.isPending ? <Loading /> : list.isError ? <ErrorNote error={list.error} /> : list.data.length > 0 ? (
        <ul className="m-0 flex list-none flex-col gap-2 p-0">
          {list.data.map((passkey) => (
            <li key={passkey.id} className="flex flex-wrap items-center gap-3 rounded-md border border-line px-3 py-2">
              <Fingerprint aria-hidden className="size-4 text-teal" />
              <span className="font-medium">{passkey.name}</span>
              <span className="text-[0.8125rem] text-ink-3">
                added <When at={passkey.createdAt} />
                {passkey.lastUsedAt ? <>, last used <When at={passkey.lastUsedAt} /></> : ", not used yet"}
              </span>
              <Button size="sm" variant="quiet" className="ml-auto" icon={<Trash2 aria-hidden className="size-3.5" />}
                pending={remove.isPending && remove.variables === passkey.id}
                onClick={() => remove.mutate(passkey.id)}>Remove</Button>
            </li>
          ))}
        </ul>
      ) : null}
      {passkeysSupported() ? (
        <form onSubmit={submit} className="flex flex-wrap items-end gap-3">
          <Field label="Name" hint="So you can tell your passkeys apart." className="min-w-48 flex-1">
            <Input value={name} onChange={(event) => setName(event.target.value)} maxLength={40}
              placeholder={defaultName()} />
          </Field>
          <Button type="submit" variant="primary" pending={add.isPending}
            icon={<Fingerprint aria-hidden className="size-4" />}>Add a passkey</Button>
        </form>
      ) : (
        <p className="text-[0.8125rem] text-ink-3">This browser cannot use passkeys.</p>
      )}
      {shownError ? <ErrorNote error={shownError} /> : null}
    </Section>
  );
}

/** A name from the device, e.g. "Windows" or "iPhone". */
function defaultName(): string {
  const agent = navigator.userAgent;
  return /iPhone/.test(agent) ? "iPhone" : /iPad/.test(agent) ? "iPad" : /Android/.test(agent) ? "Android"
    : /Mac OS X/.test(agent) ? "Mac" : /Windows/.test(agent) ? "Windows" : "Passkey";
}
