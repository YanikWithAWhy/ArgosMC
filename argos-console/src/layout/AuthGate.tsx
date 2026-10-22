import type { ReactNode } from "react";
import { LoginPage } from "../pages/LoginPage";
import { SessionProvider, useMeQuery } from "../session/session";
import { StepUpProvider } from "../session/stepUp";
import { ErrorNote, Loading } from "../ui/bits";

/** Shows the login in place of any page while nobody is logged in, so deep links still work afterwards. */
export function AuthGate({ children }: { children: ReactNode }) {
  const me = useMeQuery();
  if (me.isPending) {
    return (
      <div className="mx-auto max-w-md p-8">
        <Loading label="Checking your login…" />
      </div>
    );
  }
  if (me.isError) {
    return (
      <div className="mx-auto max-w-md p-8">
        <ErrorNote error={me.error} />
      </div>
    );
  }
  if (me.data === null) {
    return <LoginPage />;
  }
  return (
    <SessionProvider me={me.data}>
      <StepUpProvider>{children}</StepUpProvider>
    </SessionProvider>
  );
}
