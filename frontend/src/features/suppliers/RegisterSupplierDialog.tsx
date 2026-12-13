import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { supplierApi } from "@/api/client";
import { button, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { useQueryClient } from "@tanstack/react-query";

type Draft = { name: string; country: string; contactEmail: string };

// Mirrors CreateSupplierRequest.
function validateSupplier(d: Draft): Partial<Draft> {
  const errors: Partial<Draft> = {};
  if (d.name.trim().length < 2 || d.name.length > 120)
    errors.name = "Give a name of 2 to 120 characters";
  if (!/^[A-Z]{2}$/.test(d.country))
    errors.country = "Use a two-letter country code, for example IN";
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(d.contactEmail) || d.contactEmail.length > 254) {
    errors.contactEmail = "Enter a valid email address";
  }
  return errors;
}

export function RegisterSupplierDialog({ onClose }: { onClose: () => void }) {
  const client = useQueryClient();
  const [draft, setDraft] = useState<Draft>({ name: "", country: "", contactEmail: "" });
  const [errors, setErrors] = useState<Partial<Draft>>({});

  const create = useMutation({
    mutationFn: async (d: Draft) => {
      await supplierApi.POST("/api/suppliers", {
        body: { name: d.name.trim(), country: d.country, contactEmail: d.contactEmail.trim() },
      });
    },
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ["suppliers"] });
      onClose();
    },
  });

  const set =
    (key: keyof Draft, upper = false) =>
    (e: { target: { value: string } }) =>
      setDraft((d) => ({ ...d, [key]: upper ? e.target.value.toUpperCase() : e.target.value }));

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const found = validateSupplier(draft);
    setErrors(found);
    if (Object.keys(found).length === 0) create.mutate(draft);
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title="Register supplier"
      description="The supplier starts as pending until you approve it."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <Field label="Name" error={errors.name}>
          {(p) => <input {...p} className={inputClass} value={draft.name} onChange={set("name")} />}
        </Field>
        <Field label="Country" error={errors.country} hint="Two-letter ISO code">
          {(p) => (
            <input
              {...p}
              maxLength={2}
              className={`${inputClass} font-mono text-sm`}
              value={draft.country}
              onChange={set("country", true)}
            />
          )}
        </Field>
        <Field label="Contact email" error={errors.contactEmail}>
          {(p) => (
            <input
              {...p}
              type="email"
              className={inputClass}
              value={draft.contactEmail}
              onChange={set("contactEmail")}
            />
          )}
        </Field>
        {create.error && <ProblemNotice problem={create.error} />}
        <div className="flex justify-end gap-2">
          <button type="button" className={button.secondary} onClick={onClose}>
            Cancel
          </button>
          <button type="submit" className={button.primary} disabled={create.isPending}>
            Register
          </button>
        </div>
      </form>
    </Dialog>
  );
}
