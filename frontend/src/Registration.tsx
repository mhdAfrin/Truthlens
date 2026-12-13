import { useEffect, useRef, useState } from "react";
import {
  ArrowRight,
  Check,
  CheckCircle2,
  Eye,
  EyeOff,
  LockKeyhole,
  ShieldCheck,
} from "lucide-react";
import { registerAccount } from "./registrationApi";
import { validateRegistration, type Fields } from "./registrationValidation";
import { go } from "./navigation";
import { Brand } from "./UI";

export function Registration() {
  const [formData, setFormData] = useState<Fields>({ name: "", email: "", password: "" });
  const [errors, setErrors] = useState<Partial<Fields>>({});
  const [showPassword, setShowPassword] = useState(false);
  const [isBusy, setIsBusy] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");
  const [isSuccess, setIsSuccess] = useState(false);

  const nameInputRef = useRef<HTMLInputElement>(null);
  const statusRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    nameInputRef.current?.focus();
  }, []);

  useEffect(() => {
    if (isSuccess) statusRef.current?.focus();
  }, [isSuccess]);

  const passwordChecks = [
    ["8 or more characters", formData.password.length >= 8],
    ["A letter and a number", /[A-Za-z]/.test(formData.password) && /[0-9]/.test(formData.password)],
    [
      "Within the password length limit",
      !!formData.password && new TextEncoder().encode(formData.password).length <= 72,
    ],
  ] as const;

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (isBusy) return;

    setErrorMessage("");
    const validationErrors = validateRegistration(formData);
    setErrors(validationErrors);

    if (Object.keys(validationErrors).length > 0) {
      const firstErrorField = Object.keys(validationErrors)[0];
      document.getElementById("reg-" + firstErrorField)?.focus();
      return;
    }

    setIsBusy(true);
    const controller = new AbortController();
    const timeoutTimer = setTimeout(() => controller.abort(), 15000);

    try {
      const { ok, body } = await registerAccount(formData, controller.signal);
      if (!ok) {
        setErrors(body?.errors ?? {});
        setErrorMessage(body?.message ?? "We couldn’t create your account. Please try again.");
        return;
      }
      setFormData({ name: "", email: "", password: "" });
      setIsSuccess(true);
    } catch {
      setErrorMessage(
        "We couldn’t reach TruthLens. Check your connection and try again. Your account has not been confirmed."
      );
    } finally {
      clearTimeout(timeoutTimer);
      setIsBusy(false);
    }
  }

  return (
    <section className="registration">
      <div className="registration-layout">
        <aside className="account-story">
          <button
            type="button"
            className="original-brand-button auth-brand"
            aria-label="TruthLens home"
            onClick={() => go("verify")}
          >
            <Brand />
          </button>
          <div className="eyebrow">A FRESH PERSPECTIVE STARTS HERE</div>
          <h1>
            A calmer corner
            <br />
            of the <em>internet.</em>
          </h1>
          <p>
            For the questions worth asking.
            <br />
            For the stories worth understanding.
          </p>
          <div className="account-editorial" aria-hidden="true">
            <span>THE CLEARER PICTURE</span>
            <div className="editorial-sheet">
              <small>START WITH CURIOSITY</small>
              <h3>
                Read it.
                <br />
                Question it.
                <br />
                <em>Understand it.</em>
              </h3>
              <div />
              <div />
            </div>
            <span className="editorial-stamp">
              <ShieldCheck size={19} />
              YOUR JUDGMENT
              <br />
              COMES FIRST
            </span>
          </div>
          <div className="account-values">
            <div>
              <CheckCircle2 size={17} />
              <p>
                <strong>Evidence in perspective</strong>Understand the reasoning behind the finding.
              </p>
            </div>
            <div>
              <LockKeyhole size={17} />
              <p>
                <strong>A thoughtful foundation</strong>Your password is securely hashed by our API.
              </p>
            </div>
          </div>
          <small>
            Register and sign in to keep your reports together in your personal history.
          </small>
        </aside>

        <div className="registration-card card">
          <button
            type="button"
            className="original-brand-button auth-card-brand registration-card-brand"
            aria-label="TruthLens home"
            onClick={() => go("verify")}
          >
            <Brand />
          </button>
          {isSuccess ? (
            <div className="registration-success" ref={statusRef} tabIndex={-1} role="status">
              <span className="success-icon">
                <CheckCircle2 size={38} />
              </span>
              <div className="eyebrow">A CLEAR START</div>
              <h2>You’re all set.</h2>
              <p>Your TruthLens account was created successfully.</p>
              <p className="muted">You can now sign in with your email and password.</p>
              <button className="button primary" onClick={() => go("login")}>
                Sign in to TruthLens <ArrowRight size={17} />
              </button>
              <button
                className="text-button"
                onClick={() => {
                  setIsSuccess(false);
                  setTimeout(() => nameInputRef.current?.focus(), 0);
                }}
              >
                Create another account
              </button>
            </div>
          ) : (
            <>
              <span className="account-symbol">
                <LockKeyhole size={22} />
              </span>
              <div className="eyebrow">WELCOME TO TRUTHLENS</div>
              <h2>Create your account</h2>
              <p className="registration-intro">
                Already registered? Use Sign in at the top of the page.
              </p>
              <form onSubmit={handleSubmit} noValidate aria-busy={isBusy}>
                {(["name", "email", "password"] as const).map((key) => (
                  <div className="registration-field" key={key}>
                    <label htmlFor={"reg-" + key}>
                      {key === "name"
                        ? "Full name"
                        : key === "email"
                          ? "Email address"
                          : "Password"}{" "}
                      <span aria-hidden="true">*</span>
                    </label>
                    <div className="password-input">
                      <input
                        ref={key === "name" ? nameInputRef : undefined}
                        id={"reg-" + key}
                        name={key}
                        required
                        type={
                          key === "password"
                            ? showPassword
                              ? "text"
                              : "password"
                            : key === "email"
                              ? "email"
                              : "text"
                        }
                        autoComplete={key === "password" ? "new-password" : key}
                        placeholder={
                          key === "name"
                            ? "Your full name"
                            : key === "email"
                              ? "you@example.com"
                              : "Create a strong password"
                        }
                        value={formData[key]}
                        disabled={isBusy}
                        aria-invalid={!!errors[key]}
                        aria-describedby={
                          errors[key]
                            ? "error-" + key
                            : key === "password"
                              ? "password-guide"
                              : undefined
                        }
                        onChange={(e) => {
                          setFormData({ ...formData, [key]: e.target.value });
                          setErrors({ ...errors, [key]: undefined });
                          setErrorMessage("");
                        }}
                      />
                      {key === "password" && (
                        <button
                          className="password-toggle"
                          type="button"
                          disabled={isBusy}
                          aria-label={showPassword ? "Hide password" : "Show password"}
                          aria-pressed={showPassword}
                          onClick={() => setShowPassword(!showPassword)}
                        >
                          {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
                        </button>
                      )}
                    </div>
                    {errors[key] && (
                      <p className="field-error" id={"error-" + key}>
                        {errors[key]}
                      </p>
                    )}
                  </div>
                ))}
                <div id="password-guide" className="password-guide">
                  {passwordChecks.map(([label, ok]) => (
                    <span key={label} className={ok ? "met" : ""}>
                      <Check size={13} />
                      {label}
                    </span>
                  ))}
                </div>
                {errorMessage && (
                  <div className="registration-error" role="alert">
                    {errorMessage}
                  </div>
                )}
                <button className="button primary register-submit" disabled={isBusy} type="submit">
                  {isBusy ? "Creating your account…" : "Create account"}
                  {!isBusy && <ArrowRight size={17} />}
                </button>
                <p className="account-security">
                  <LockKeyhole size={13} />
                  Your password is securely hashed on our server.
                </p>
              </form>
              <div className="account-footnote">
                <ShieldCheck size={17} />
                <span>
                  Only the essentials. Your name, email, and a secure password. All fields are
                  required.
                </span>
              </div>
            </>
          )}
        </div>
      </div>
    </section>
  );
}
