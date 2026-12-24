import { Link } from "@tanstack/react-router";
import { landingFor } from "@/auth/roles";
import { useSession } from "@/auth/useSession";

const LANDING_LABEL = {
  "/suppliers": "Go to suppliers",
  "/audits": "Go to my audits",
  "/my/assets": "Go to my assets",
};

export function Forbidden() {
  const { user, signOut } = useSession();
  const landing = landingFor(user.roles);
  return (
    <section className="max-w-md space-y-3">
      <h1 className="text-xl font-medium">No access</h1>
      <p className="text-text-2">Your role cannot open this page.</p>
      {landing ? (
        <Link to={landing} className="font-medium text-accent-ink underline underline-offset-4">
          {LANDING_LABEL[landing]}
        </Link>
      ) : (
        <button
          type="button"
          onClick={signOut}
          className="font-medium text-accent-ink underline underline-offset-4"
        >
          Sign out
        </button>
      )}
    </section>
  );
}
