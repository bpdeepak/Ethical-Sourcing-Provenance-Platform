import { ChevronDown, LogOut, User } from "lucide-react";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useSession } from "@/auth/useSession";

export function UserMenu() {
  const { user, signOut } = useSession();
  return (
    <DropdownMenu>
      <DropdownMenuTrigger
        className="flex h-(--control-h) items-center gap-2 rounded-control px-3 text-sm text-text-2 transition-colors duration-(--dur-fast) ease-(--ease) hover:bg-text/5 hover:text-text"
        aria-label={`Account menu for ${user.name}`}
      >
        <User size={16} strokeWidth={1.5} aria-hidden="true" />
        <span>{user.name}</span>
        <ChevronDown size={16} strokeWidth={1.5} aria-hidden="true" />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="min-w-44">
        <DropdownMenuItem onSelect={signOut}>
          <LogOut size={16} strokeWidth={1.5} aria-hidden="true" />
          Sign out
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
