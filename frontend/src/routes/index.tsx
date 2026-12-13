import { createFileRoute } from "@tanstack/react-router";
import { redirectToLanding } from "@/auth/guards";

export const Route = createFileRoute("/")({ beforeLoad: redirectToLanding });
