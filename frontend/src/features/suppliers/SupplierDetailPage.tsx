import { Link } from "@tanstack/react-router";
import { ArrowRight } from "lucide-react";
import { useSession } from "@/auth/useSession";
import { cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { StatusBadge } from "@/ui/StatusBadge";
import { CertificatesPanel } from "./CertificatesPanel";
import { LifecycleActions } from "./LifecycleActions";
import { useSupplier } from "./queries";
import { SitesPanel } from "./SitesPanel";
import { TrustHistory } from "./TrustHistory";

export function SupplierDetailPage({ supplierId }: { supplierId: string }) {
  const { user } = useSession();
  const canReview = user.roles.includes("officer");
  const { data: s, error, refetch } = useSupplier(supplierId);

  if (error) return <ProblemNotice problem={error} onRetry={() => void refetch()} />;
  if (!s) return <p className="text-text-2">Loading supplier</p>;

  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-start justify-between gap-6">
        <div>
          <div className="flex items-center gap-3">
            <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">{s.name}</h1>
            <StatusBadge status={s.status} />
          </div>
          <p className="mt-1 text-text-2">
            <span className="font-mono text-sm">{s.id}</span> &middot; {s.country} &middot;{" "}
            {s.contactEmail}
          </p>
          {s.status === "BANNED" && s.bannedReason && (
            <p className="mt-2 text-sm text-text-muted">Banned: {s.bannedReason}</p>
          )}
        </div>
        {canReview && <LifecycleActions supplierId={s.id} status={s.status} />}
      </div>
      <CertificatesPanel supplierId={s.id} canReview={canReview} />
      <div className="grid grid-cols-2 items-start gap-6">
        <div className="flex flex-col gap-6">
          <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="profile-h">
            <h2 id="profile-h" className="text-md leading-6 font-medium">
              Profile
            </h2>
            <dl className="grid grid-cols-[120px_minmax(0,1fr)] gap-x-4 gap-y-3">
              <dt className="text-text-muted">Name</dt>
              <dd>{s.name}</dd>
              <dt className="text-text-muted">Country</dt>
              <dd className="font-mono text-sm">{s.country}</dd>
              <dt className="text-text-muted">Contact</dt>
              <dd>{s.contactEmail}</dd>
              <dt className="text-text-muted">Trust score</dt>
              <dd className="font-mono text-sm">{s.trustScore}</dd>
            </dl>
            {canReview && (
              <>
                <hr className="border-hairline" />
                <Link
                  to="/assets"
                  search={{ holder: s.id }}
                  className="inline-flex items-center gap-2 font-medium text-accent-ink hover:underline hover:underline-offset-4"
                >
                  Assets held by this supplier
                  <ArrowRight className="size-4" strokeWidth={1.5} aria-hidden="true" />
                </Link>
              </>
            )}
          </section>
          <SitesPanel supplierId={s.id} sites={s.sites} canEdit={false} />
        </div>
        <TrustHistory supplierId={s.id} />
      </div>
    </div>
  );
}
