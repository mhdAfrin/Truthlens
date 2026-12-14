import { ThemeProvider } from "./Theme";
import { AuthProvider } from "./AuthContext";
import { AdminWorkspace } from "./AdminWorkspace";
import { PublicWorkspace } from "./PublicWorkspace";
import "./styles/app.css";
import "./styles/original-workspace.css";
import "./styles/integration.css";
import "./styles/admin.css";
import "./styles/theme.css";

export default function App() {
  const isAdmin = location.pathname.replace(/\/$/, "") === "/admin";
  return (
    <ThemeProvider><AuthProvider>
      {isAdmin ? <AdminWorkspace /> : <PublicWorkspace />}
    </AuthProvider></ThemeProvider>
  );
}
