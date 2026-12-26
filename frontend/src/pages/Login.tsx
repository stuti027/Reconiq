import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "../auth/AuthContext";
import { CurrencyStrip } from "../components/CurrencyStrip";
import "./Login.css";

const INTRO_SEEN_KEY = "reconiq.introSeen";
const INTRO_MS = 1450;
const HANDOFF_MS = 650;

type Phase = "intro" | "handoff" | "ready";

function firstPhase(): Phase {
  const seen = sessionStorage.getItem(INTRO_SEEN_KEY) !== null;
  const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  return seen || reducedMotion ? "ready" : "intro";
}

function LoginScreen({ returnPath }: { returnPath: string }) {
  const { status, login } = useAuth();
  const [phase, setPhase] = useState<Phase>(firstPhase);
  const [leaving, setLeaving] = useState(false);
  const [failed, setFailed] = useState(status === "error");
  const wordmarkRef = useRef<HTMLHeadingElement>(null);

  // The wordmark always sits in the box. The intro only moves it to the middle of the screen with a transform,
  // so removing the transform is the glide into place.
  useLayoutEffect(() => {
    const wordmark = wordmarkRef.current;
    if (phase !== "intro" || !wordmark) return;
    const x = wordmark.offsetLeft + wordmark.offsetWidth / 2;
    const y = wordmark.offsetTop + wordmark.offsetHeight / 2;
    const box = wordmark.offsetParent?.getBoundingClientRect();
    wordmark.style.setProperty("--intro-x", `${window.innerWidth / 2 - (box?.left ?? 0) - x}px`);
    wordmark.style.setProperty("--intro-y", `${window.innerHeight / 2 - (box?.top ?? 0) - y}px`);
  }, [phase]);

  useEffect(() => {
    sessionStorage.setItem(INTRO_SEEN_KEY, "1");
    if (phase === "ready") return;
    const next = phase === "intro" ? "handoff" : "ready";
    const timer = window.setTimeout(() => setPhase(next), phase === "intro" ? INTRO_MS : HANDOFF_MS);
    return () => window.clearTimeout(timer);
  }, [phase]);

  const onLogin = () => {
    // After a failed start the Keycloak client is unusable, so start again from a clean page.
    if (status === "error") {
      window.location.reload();
      return;
    }
    setLeaving(true);
    login(returnPath).catch(() => {
      setLeaving(false);
      setFailed(true);
    });
  };

  return (
    <div className={`login-page login-${phase}`}>
      <CurrencyStrip />
      <main className="login-area">
        <div className="login-box">
          <h1 className="login-wordmark" ref={wordmarkRef} aria-label="ReconIQ">
            <span className="login-recon" aria-hidden="true">Recon</span>
            <span className="login-iq" aria-hidden="true">IQ</span>
            <span className="login-tick" aria-hidden="true">✓</span>
          </h1>
          <div className="login-body">
            {failed && (
              <p className="login-error" role="alert">
                Can&apos;t reach the login service. Try again.
              </p>
            )}
            <button type="button" className="login-button" onClick={onLogin} disabled={leaving}>
              Log in
            </button>
          </div>
        </div>
      </main>
    </div>
  );
}

export default function Login() {
  const { status } = useAuth();
  const location = useLocation();
  const returnPath = (location.state as { from?: string } | null)?.from ?? "/overview";

  if (status === "loading") return null;
  // Also covers development mode, where there is nothing to log in to.
  if (status === "authenticated") return <Navigate to={returnPath} replace />;
  return <LoginScreen returnPath={returnPath} />;
}
