import { Link } from "react-router";

export function NotFound() {
  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-3 px-4 py-12">
      <h1>Nothing here</h1>
      <p className="text-ink-2">
        This address does not lead to a page of the Console. <Link to="/cases" className="link">Open the queue</Link>{" "}
        or search for a player above.
      </p>
    </div>
  );
}
