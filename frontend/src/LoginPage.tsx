import { useEffect, useRef, useState } from "react";
import { ArrowRight, Eye, EyeOff, LockKeyhole, ShieldCheck } from "lucide-react";
import { go } from "./navigation";
import { useAuth } from "./AuthContext";
import { Brand } from "./UI";

export function LoginPage() {
  const { user, login } = useAuth();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [isBusy, setIsBusy] = useState(false);
  const [error, setError] = useState("");

  const firstInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    firstInputRef.current?.focus();
  }, []);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (isBusy) return;

    if (!email.trim() || !password) {
      setError("Enter your email and password.");
      return;
    }

    setIsBusy(true);
    setError("");

    try {
      await login(email, password);
      setPassword("");
      go("verify");
    } catch (err) {
      setError((err as Error).message);
      setPassword("");
    } finally {
      setIsBusy(false);
    }
  }

  if (user) {
    return (
      <div className="auth-panel">
        <button
          type="button"
          className="original-brand-button auth-panel-brand"
          aria-label="TruthLens home"
          onClick={() => go("verify")}
        >
          <Brand />
        </button>
        <ShieldCheck size={30} />
        <h1>You’re signed in.</h1>
        <p>Welcome back, {user.name}.</p>
        <button className="button primary" onClick={() => go("verify")}>
          Go to verification <ArrowRight size={17} />
        </button>
      </div>
    );
  }

  return (
    <div className="auth-layout">
      <aside className="auth-intro">
        <button
          type="button"
          className="original-brand-button auth-brand"
          aria-label="TruthLens home"
          onClick={() => go("verify")}
        >
          <Brand />
        </button>
        <span className="eyebrow">YOUR PERSONAL WORKSPACE</span>
        <h1>
          Welcome back.
          <br />
          Keep your perspective.
        </h1>
        <p>Sign in to access your account and continue exploring the evidence.</p>
        <div>
          <ShieldCheck size={24} />
          <p>
            Your account stays protected. Sign out when you finish, especially on a shared device.
          </p>
        </div>
        <small>New to TruthLens?</small>
        <button className="button quiet" onClick={() => go("register")}>
          Create an account <ArrowRight size={16} />
        </button>
      </aside>

      <section className="auth-form">
        <button
          type="button"
          className="original-brand-button auth-card-brand"
          aria-label="TruthLens home"
          onClick={() => go("verify")}
        >
          <Brand />
        </button>
        <span className="account-symbol">
          <LockKeyhole size={23} />
        </span>
        <h2>Sign in to TruthLens</h2>
        <p>Use the email and password you registered with.</p>
        <form onSubmit={handleSubmit} noValidate aria-busy={isBusy}>
          <div className="registration-field">
            <label htmlFor="login-email">Email address</label>
            <input
              ref={firstInputRef}
              id="login-email"
              type="email"
              autoComplete="username"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              disabled={isBusy}
              required
            />
          </div>
          <div className="registration-field">
            <label htmlFor="login-password">Password</label>
            <div className="password-input">
              <input
                id="login-password"
                name="password"
                type={showPassword ? "text" : "password"}
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                disabled={isBusy}
                required
              />
              <button
                type="button"
                className="password-toggle"
                aria-label={showPassword ? "Hide password" : "Show password"}
                aria-pressed={showPassword}
                onClick={() => setShowPassword(!showPassword)}
                disabled={isBusy}
              >
                {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
              </button>
            </div>
          </div>
          {error && (
            <p className="registration-error" role="alert">
              {error}
            </p>
          )}
          <button className="button primary register-submit" disabled={isBusy} type="submit">
            {isBusy ? "Signing in…" : "Sign in"}
            <ArrowRight size={17} />
          </button>
        </form>
        <p className="auth-footnote">Your session expires after 30 minutes of inactivity.</p>
        <button className="text-button" onClick={() => go("register")}>
          Don’t have an account? Register
        </button>
      </section>
    </div>
  );
}
