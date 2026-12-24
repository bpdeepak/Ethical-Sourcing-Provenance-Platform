import { Outlet } from "@tanstack/react-router";
import { useSession } from "@/auth/useSession";
import { LiveUpdates } from "@/features/live/LiveUpdates";
import { ArrivalMessage } from "@/features/notifications/ArrivalMessage";
import { NotificationBell } from "@/features/notifications/NotificationBell";
import { ThemeToggle } from "@/theme/ThemeToggle";
import { Breadcrumbs } from "./Breadcrumbs";
import { Sidebar } from "./Sidebar";
import { UserMenu } from "./UserMenu";

export function Shell() {
  const { user } = useSession();
  return (
    <div className="flex min-h-screen">
      <LiveUpdates />
      <ArrivalMessage />
      <Sidebar user={user} />
      <div className="min-w-0 flex-1">
        <header className="flex h-14 items-center justify-between border-b border-hairline px-8">
          <Breadcrumbs />
          <div className="flex items-center gap-2">
            <NotificationBell />
            <ThemeToggle />
            <UserMenu />
          </div>
        </header>
        <main className="max-w-[1200px] p-8">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
