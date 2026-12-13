import type { components } from "@/api/provenance";
import { DirectoryNotice } from "@/features/directory/DirectoryNotice";
import { useDirectory } from "@/features/directory/useDirectory";
import { cardClass } from "@/ui/controls";
import { formatWhen, shortId } from "@/ui/format";

type EventView = components["schemas"]["EventView"];

const typeLabel: Record<EventView["type"], string> = {
  CREATE: "Created",
  TRANSFORM: "Transformed",
  SHIP: "Shipped",
  RECEIVE: "Received",
  CANCEL_SHIPMENT: "Shipment cancelled",
};

export function EventsPanel({ events }: { events: EventView[] }) {
  const { supplierName, failed } = useDirectory(events.map((e) => e.actorSupplierId));
  return (
    <section className={cardClass} aria-labelledby="events-h">
      <h2 id="events-h" className="px-5 pt-4 pb-2 text-md leading-6 font-medium">
        Ledger events
      </h2>
      <DirectoryNotice failed={failed} />
      <table className="w-full border-collapse">
        <thead>
          <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
            <th scope="col" className="h-10 px-5 font-medium">
              Event
            </th>
            <th scope="col" className="h-10 px-4 font-medium">
              When
            </th>
            <th scope="col" className="h-10 px-4 font-medium">
              By
            </th>
            <th scope="col" className="h-10 px-5 text-right font-medium">
              Hash
            </th>
          </tr>
        </thead>
        <tbody>
          {events.map((e, i) => (
            <tr key={e.eventId} className="border-b border-hairline last:border-0">
              <td className="h-11 px-5">
                <span className="mr-2 font-mono text-sm text-text-muted">{i + 1}</span>
                {typeLabel[e.type]}
              </td>
              <td className="px-4 text-text-2">{formatWhen(e.occurredAt)}</td>
              <td className="px-4 text-text-2">
                {supplierName(e.actorSupplierId) ?? (
                  <code className="font-mono text-sm">{e.actorSupplierId}</code>
                )}
              </td>
              <td className="px-5 text-right">
                <code className="font-mono text-sm text-text-muted" title={e.hash}>
                  {shortId(e.hash)}
                </code>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}
