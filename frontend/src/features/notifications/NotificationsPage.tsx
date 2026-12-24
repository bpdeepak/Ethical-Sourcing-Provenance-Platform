import { Link } from "@tanstack/react-router";
import { Check } from "lucide-react";
import { useSession } from "@/auth/useSession";
import type { NotificationResponse } from "@/features/live/readStream";
import { cn } from "@/lib/utils";
import { button, cardClass } from "@/ui/controls";
import { FilterTabs } from "@/ui/FilterTabs";
import { formatWhen } from "@/ui/format";
import { ListPager } from "@/ui/ListPager";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { SeverityBadge } from "@/ui/SeverityBadge";
import { EmailSettings } from "./EmailSettings";
import { INBOX_PAGE_SIZE, useInbox, useMarkAllRead, useMarkRead, useUnreadCount } from "./queries";
import { subjectLink } from "./subjectLink";

type Props = { unread: boolean; page: number; onChange: (unread: boolean, page: number) => void };

export function NotificationsPage({ unread, page, onChange }: Props) {
  const { data, error, refetch } = useInbox(unread, page);
  const count = useUnreadCount().data?.unread;
  const markRead = useMarkRead();
  const markAll = useMarkAllRead();
  const rows = data?.content ?? [];
  // "Up to the newest one on screen", so nothing unseen is marked.
  const newest = rows.reduce<string | undefined>(
    (max, n) => (!max || Date.parse(n.createdAt) > Date.parse(max) ? n.createdAt : max),
    undefined,
  );
  const writeError = markRead.error ?? markAll.error;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Notifications</h1>
        <p className="mt-1 text-text-2">What needs your attention, newest first.</p>
      </div>
      <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_344px]">
        <section className={cardClass} aria-label="Inbox">
          <div className="flex flex-wrap items-center justify-between gap-4 px-5 py-4">
            <FilterTabs
              label="Show"
              options={["UNREAD"]}
              value={unread ? "UNREAD" : undefined}
              counts={{ UNREAD: count }}
              onChange={(value) => onChange(value === "UNREAD", 0)}
            />
            {page === 0 && newest && (
              <button
                type="button"
                className={button.small}
                disabled={markAll.isPending}
                onClick={() => markAll.mutate(newest)}
              >
                <Check className="size-4" strokeWidth={1.5} aria-hidden="true" />
                Mark all as read
              </button>
            )}
          </div>
          {(error || writeError) && (
            <div className="px-5 pb-4">
              <ProblemNotice
                problem={error ?? writeError}
                onRetry={error ? () => void refetch() : undefined}
              />
            </div>
          )}
          <ul>
            {rows.map((n) => (
              <li key={n.id} className="border-t border-hairline">
                <Row notification={n} onRead={() => !n.read && markRead.mutate(n.id)} />
              </li>
            ))}
          </ul>
          {data?.page.totalElements === 0 && (
            <p className="border-t border-hairline px-5 py-6 text-text-2">
              {unread ? "Nothing unread." : "No notifications yet."}
            </p>
          )}
          {data && (
            <ListPager
              page={page}
              size={INBOX_PAGE_SIZE}
              total={data.page.totalElements}
              onPage={(next) => onChange(unread, next)}
            />
          )}
        </section>
        <EmailSettings />
      </div>
    </div>
  );
}

function Row({ notification, onRead }: { notification: NotificationResponse; onRead: () => void }) {
  const { roles } = useSession().user;
  const link = subjectLink(notification, roles);
  const { title, body, severity, occurredAt, read } = notification;
  const className = "flex w-full gap-3 px-5 py-4 text-left text-sm hover:bg-muted";
  const content = (
    <>
      <span
        aria-hidden="true"
        className={cn("mt-1.5 size-2 shrink-0 rounded-full", !read && "bg-accent")}
      />
      <span className="min-w-0 flex-1">
        <span className={cn("block", read ? "text-text-2" : "font-medium")}>{title}</span>
        <span className="mt-1 block text-text-2">{body}</span>
        {severity && (
          <span className="mt-1 block">
            <SeverityBadge severity={severity} />
          </span>
        )}
      </span>
      <span className="shrink-0 text-right text-text-muted">
        <span className="block">{formatWhen(occurredAt)}</span>
        {!read && <span className="mt-1 block font-medium text-accent">Unread</span>}
      </span>
    </>
  );
  return link ? (
    <Link {...link} className={className} onClick={onRead}>
      {content}
    </Link>
  ) : (
    <button type="button" className={className} onClick={onRead}>
      {content}
    </button>
  );
}
