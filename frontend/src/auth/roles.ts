import type { UserRole } from "./AuthContext";

export interface NavigationItem {
  label: string;
  path: string;
  allowedRoles: UserRole[];
}

export const navigationItems: NavigationItem[] = [
  {
    label: "Overview",
    path: "/overview",
    allowedRoles: ["VIEWER", "REVIEWER", "ADMIN"],
  },
  {
    label: "Transactions",
    path: "/transactions",
    allowedRoles: ["VIEWER", "REVIEWER", "ADMIN"],
  },
  {
    label: "Investigations",
    path: "/investigations",
    allowedRoles: ["VIEWER", "REVIEWER", "ADMIN"],
  },
  {
    label: "Review Queue",
    path: "/review",
    allowedRoles: ["REVIEWER", "ADMIN"],
  },
  {
    label: "Audit Trail",
    path: "/audit",
    allowedRoles: ["ADMIN"],
  },
];
