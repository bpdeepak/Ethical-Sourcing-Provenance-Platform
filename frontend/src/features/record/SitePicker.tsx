import type { components } from "@/api/supplier";
import { inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";

type Site = components["schemas"]["SiteResponse"];

type Props = {
  sites: Site[];
  value: string;
  onChange: (id: string) => void;
  error?: string;
  label?: string;
};

export function SitePicker({ sites, value, onChange, error, label = "Site" }: Props) {
  return (
    <Field label={label} error={error} hint="Only your own sites are listed">
      {(p) => (
        <select
          {...p}
          className={inputClass}
          value={value}
          onChange={(e) => onChange(e.target.value)}
        >
          <option value="">Choose a site</option>
          {sites.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </select>
      )}
    </Field>
  );
}
