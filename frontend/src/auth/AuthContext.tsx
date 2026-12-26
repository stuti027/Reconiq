import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";
import { setDevIdentity } from "../lib/api";
import {
  AUTH_MODE,
  readIdentity,
  redirectToLogin,
  redirectToLogout,
  startSession,
  watchSession,
} from "./keycloak";

export type UserRole = "VIEWER" | "REVIEWER" | "ADMIN";

export type AuthStatus = "loading" | "authenticated" | "unauthenticated" | "error";

interface AuthContextType {
  username: string;
  role: UserRole;
  /** Development mode only: switches the simulated role. */
  setRole: (role: UserRole) => void;
  isDevMode: boolean;
  status: AuthStatus;
  /** True once after returning from a Keycloak login, never after a reload or token refresh. */
  justLoggedIn: boolean;
  clearJustLoggedIn: () => void;
  login: (returnPath: string) => Promise<void>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

interface AuthProviderProps {
  children: ReactNode;
}

const noop = () => undefined;
const asyncNoop = async () => undefined;

function DevAuthProvider({ children }: AuthProviderProps) {
  const [username] = useState("shravy");
  const [role, setRole] = useState<UserRole>("VIEWER");

  useEffect(() => {
    setDevIdentity(username, role);
  }, [username, role]);

  return (
    <AuthContext.Provider
      value={{
        username,
        role,
        setRole,
        isDevMode: true,
        status: "authenticated",
        justLoggedIn: false,
        clearJustLoggedIn: noop,
        login: asyncNoop,
        logout: asyncNoop,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

function KeycloakAuthProvider({ children }: AuthProviderProps) {
  const [status, setStatus] = useState<AuthStatus>("loading");
  const [identity, setIdentity] = useState<{ username: string; role: UserRole }>({
    username: "",
    role: "VIEWER",
  });
  const [justLoggedIn, setJustLoggedIn] = useState(false);

  useEffect(() => {
    let active = true;

    watchSession(
      () => setIdentity(readIdentity()),
      () => setStatus("unauthenticated")
    );

    startSession()
      .then(({ authenticated, returnedFromLogin }) => {
        if (!active) return;
        if (authenticated) setIdentity(readIdentity());
        setJustLoggedIn(returnedFromLogin);
        setStatus(authenticated ? "authenticated" : "unauthenticated");
      })
      .catch(() => {
        if (active) setStatus("error");
      });

    return () => {
      active = false;
    };
  }, []);

  return (
    <AuthContext.Provider
      value={{
        ...identity,
        setRole: noop,
        isDevMode: false,
        status,
        justLoggedIn,
        clearJustLoggedIn: () => setJustLoggedIn(false),
        login: redirectToLogin,
        logout: redirectToLogout,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

const ModeAuthProvider = AUTH_MODE === "keycloak" ? KeycloakAuthProvider : DevAuthProvider;

export function AuthProvider({ children }: AuthProviderProps) {
  return <ModeAuthProvider>{children}</ModeAuthProvider>;
}

export function useAuth(): AuthContextType {
  const context = useContext(AuthContext);

  if (!context) {
    throw new Error("useAuth must be used within an AuthProvider");
  }

  return context;
}
