import { Navigate, Route, Routes } from "react-router-dom";
import { AppLayout } from "./components/AppLayout";
import Investigations from "./pages/Investigations";
import Overview from "./pages/Overview";
import Review from "./pages/Review";
import Transactions from "./pages/Transactions";
import Audit from "./pages/Audit";

function PlaceholderPage({ title }: { title: string }) {
  return (
    <div>
      <h1>{title}</h1>
      <p>This page is under development.</p>
    </div>
  );
}

export default function App() {
  return (
    <Routes>
      <Route element={<AppLayout />}>
        <Route path="/" element={<Navigate to="/overview" replace />} />
        <Route path="/overview" element={<Overview />} />
        <Route path="/transactions" element={<Transactions />} />
        <Route path="/investigations" element={<Investigations />} />
        <Route path="/review" element={<Review />} />
        <Route path="/audit" element={<Audit />} />
      </Route>

      <Route path="/login" element={<PlaceholderPage title="Login" />} />
      <Route path="*" element={<Navigate to="/overview" replace />} />
    </Routes>
  );
}
