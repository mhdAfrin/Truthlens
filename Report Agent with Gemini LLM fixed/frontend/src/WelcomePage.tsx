import { ThemeToggle } from "./Theme";
import { ArrowRight, ShieldCheck, UserPlus } from "lucide-react";
import { Brand } from "./UI";
import { go } from "./navigation";

export function WelcomePage() {
  return (
    <div className="welcome-screen"><div className="welcome-theme"><ThemeToggle /></div>
      <div className="welcome-content">
        <div className="welcome-brand">
          <Brand />
        </div>
        <span className="welcome-eyebrow">EVIDENCE, IN PERSPECTIVE</span>
        <h1>
          Investigate the facts.
          <br />
          Keep your perspective.
        </h1>
        <p className="welcome-tagline">
          Verify claims, inspect supporting and challenging evidence, and keep your investigation
          reports organized in one calm workspace.
        </p>
        <div className="welcome-actions">
          <button type="button" className="button primary welcome-login" onClick={() => go("login")}>
            Login
            <ArrowRight size={17} />
          </button>
          <button
            type="button"
            className="button quiet welcome-register"
            onClick={() => go("register")}
          >
            <UserPlus size={17} />
            Create account
          </button>
        </div>
        <div className="welcome-note">
          <ShieldCheck size={16} />
          <span>Transparent methods. Your judgment comes first.</span>
        </div>
      </div>
    </div>
  );
}
