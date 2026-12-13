import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { supplierApi } from "@/api/client";
import { SitesPanel } from "@/features/suppliers/SitesPanel";
import { useMe, useRefreshSupplier, useSupplier } from "@/features/suppliers/queries";
import { button, cardClass, inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { StatusBadge } from "@/ui/StatusBadge";
import type { SupplierResponse } from "@/features/suppliers/model";

export function MyProfilePage() {
  const me = useMe();
  const supplierId = me.data?.supplierId ?? undefined;
  const supplier = useSupplier(supplierId);

  if (me.error) return <ProblemNotice problem={me.error} onRetry={() => void me.refetch()} />;
  if (me.data && !supplierId)
    return <p className="text-text-2">Your account is not linked to a supplier.</p>;
  if (supplier.error)
    return <ProblemNotice problem={supplier.error} onRetry={() => void supplier.refetch()} />;
  if (!supplier.data) return <p className="text-text-2">Loading profile</p>;

  const s = supplier.data;
  return (
    <div className="flex flex-col gap-6">
      <div>
        <div className="flex items-center gap-3">
          <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">{s.name}</h1>
          <StatusBadge status={s.status} />
        </div>
        <p className="mt-1 text-text-2">
          <span className="font-mono text-sm">{s.id}</span> &middot; Trust score{" "}
          <span className="font-mono text-sm">{s.trustScore}</span>
        </p>
      </div>
      <div className="grid max-w-[1000px] grid-cols-2 items-start gap-6">
        <ProfileForm key={s.id} supplier={s} />
        <SitesPanel supplierId={s.id} sites={s.sites} canEdit />
      </div>
    </div>
  );
}

// Mirrors UpdateProfileRequest.
function ProfileForm({ supplier }: { supplier: SupplierResponse }) {
  const refresh = useRefreshSupplier(supplier.id);
  const [name, setName] = useState(supplier.name);
  const [email, setEmail] = useState(supplier.contactEmail);
  const [errors, setErrors] = useState<{ name?: string; email?: string }>({});
  const [saved, setSaved] = useState(false);
  const [seen, setSeen] = useState({ name: supplier.name, email: supplier.contactEmail });

  // Adopt newer server values unless the user has edited; edits win and the backend version check guards the save.
  if (seen.name !== supplier.name || seen.email !== supplier.contactEmail) {
    if (name === seen.name) setName(supplier.name);
    if (email === seen.email) setEmail(supplier.contactEmail);
    setSeen({ name: supplier.name, email: supplier.contactEmail });
  }

  const save = useMutation({
    mutationFn: async () => {
      await supplierApi.PUT("/api/suppliers/{id}/profile", {
        params: { path: { id: supplier.id } },
        body: { name: name.trim(), contactEmail: email.trim() },
      });
    },
    onSuccess: async () => {
      await refresh();
      setSaved(true);
    },
  });

  function submit(e: React.FormEvent) {
    e.preventDefault();
    setSaved(false);
    const found = {
      name:
        name.trim().length < 2 || name.length > 120
          ? "Give a name of 2 to 120 characters"
          : undefined,
      email:
        /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) && email.length <= 254
          ? undefined
          : "Enter a valid email address",
    };
    setErrors(found);
    if (!found.name && !found.email) save.mutate();
  }

  return (
    <form
      onSubmit={submit}
      noValidate
      className={`${cardClass} flex flex-col gap-4 p-5`}
      aria-labelledby="profile-h"
    >
      <h2 id="profile-h" className="text-md leading-6 font-medium">
        Profile
      </h2>
      <Field label="Name" error={errors.name}>
        {(p) => (
          <input
            {...p}
            className={inputClass}
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              setSaved(false);
            }}
          />
        )}
      </Field>
      <Field label="Contact email" error={errors.email}>
        {(p) => (
          <input
            {...p}
            type="email"
            className={inputClass}
            value={email}
            onChange={(e) => {
              setEmail(e.target.value);
              setSaved(false);
            }}
          />
        )}
      </Field>
      {save.error && <ProblemNotice problem={save.error} />}
      <div className="flex items-center justify-end gap-3">
        {saved && <span className="text-sm text-text-muted">Saved</span>}
        <button type="submit" className={button.primary} disabled={save.isPending}>
          Save profile
        </button>
      </div>
    </form>
  );
}
