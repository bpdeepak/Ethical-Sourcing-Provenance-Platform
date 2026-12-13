import { X } from "lucide-react";
import { Dialog as Radix } from "radix-ui";
import type { ReactNode } from "react";

type Props = {
  open: boolean;
  onClose: () => void;
  title: string;
  description: string;
  children: ReactNode;
};

export function Dialog({ open, onClose, title, description, children }: Props) {
  return (
    <Radix.Root open={open} onOpenChange={(o) => !o && onClose()}>
      <Radix.Portal>
        <Radix.Overlay className="fixed inset-0 bg-black/40" />
        <Radix.Content className="fixed top-1/2 left-1/2 flex max-h-[90vh] w-[calc(100vw-32px)] max-w-md -translate-x-1/2 -translate-y-1/2 flex-col gap-4 overflow-y-auto rounded-card border border-hairline bg-surface-raised p-6 shadow-pop">
          <div className="flex items-start justify-between gap-4">
            <div className="space-y-1">
              <Radix.Title className="text-md leading-6 font-medium">{title}</Radix.Title>
              <Radix.Description className="text-text-2">{description}</Radix.Description>
            </div>
            <Radix.Close
              aria-label="Close"
              className="grid size-8 shrink-0 place-items-center rounded-control text-text-muted hover:bg-muted hover:text-text"
            >
              <X className="size-4" strokeWidth={1.5} aria-hidden="true" />
            </Radix.Close>
          </div>
          {children}
        </Radix.Content>
      </Radix.Portal>
    </Radix.Root>
  );
}
