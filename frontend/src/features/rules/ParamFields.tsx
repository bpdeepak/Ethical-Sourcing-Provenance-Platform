import { useId } from "react";
import { inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { editable, type Param } from "./queries";

type Props = {
  params: Param[];
  values: Record<string, string>;
  errors: Record<string, string>;
  onChange: (key: string, value: string) => void;
};

export function ParamFields({ params, values, errors, onChange }: Props) {
  const unitId = useId();
  return params.map((p) =>
    editable(p) ? (
      <Field key={p.key} label={p.label} error={errors[p.key]} hint={hint(p)}>
        {(props) => (
          <div className="flex items-center gap-2">
            <input
              {...props}
              aria-describedby={[p.unit && `${unitId}-${p.key}`, props["aria-describedby"]]
                .filter(Boolean)
                .join(" ")}
              type="number"
              name={p.key}
              min={p.minimum}
              max={p.maximum}
              step={p.type === "integer" ? 1 : "any"}
              required={p.required}
              value={values[p.key]}
              onChange={(e) => onChange(p.key, e.target.value)}
              className={`${inputClass} text-right font-mono text-sm`}
            />
            {p.unit && (
              <span id={`${unitId}-${p.key}`} className="text-text-muted">
                {p.unit}
              </span>
            )}
          </div>
        )}
      </Field>
    ) : (
      <p key={p.key} className="text-sm text-negative">
        {p.label} cannot be edited here, so this rule cannot be saved here.
      </p>
    ),
  );
}

function hint({ minimum, maximum, default: fallback }: Param) {
  return [
    minimum !== undefined && maximum !== undefined && `From ${minimum} to ${maximum}.`,
    fallback !== undefined && `The default is ${fallback}.`,
  ]
    .filter(Boolean)
    .join(" ");
}
