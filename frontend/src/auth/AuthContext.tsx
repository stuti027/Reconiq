import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";
import { setDevIdentity } from "../lib/api";

export type UserRole = "VIEWER" | "REVIEWER" | "ADMIN";

interface AuthContextType {
  username: string;
  role: UserRole;
  setRole: (role: UserRole) => void;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

interface AuthProviderProps {
  children: ReactNode;
}

export function AuthProvider({ children }: AuthProviderProps) {
  const [username] = useState("shravy");
  const [role, setRole] = useState<UserRole>("VIEWER");

  useEffect(() => {
    setDevIdentity(username, role);
  }, [username, role]);

  return (
    <AuthContext.Provider value={{ username, role, setRole }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextType {
  const context = useContext(AuthContext);

  if (!context) {
    throw new Error("useAuth must be used within an AuthProvider");
  }

  return context;
}
