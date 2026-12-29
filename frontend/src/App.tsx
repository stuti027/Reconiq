import { Navigate, Route, Routes } from "react-router-dom";
import { RequireAuth } from "./auth/RequireAuth";
import { AppLayout } from "./components/AppLayout";
import AnomaliesSection from "./pages/AnomaliesSection";
import Investigations from "./pages/Investigations";
import Login from "./pages/Login";
import Overview from "./pages/Overview";
import Review from "./pages/Review";
import Transactions from "./pages/Transactions";
import Audit from "./pages/Audit";

export default function App() {
  return (
    <Routes>
      <Route element={<RequireAuth />}>
        <Route element={<AppLayout />}>
          <Route path="/" element={<Navigate to="/overview" replace />} />
          <Route path="/overview" element={<Overview />} />
          <Route path="/transactions" element={<Transactions />} />
          <Route
            path="/investigations"
            element={
              <>
                <Investigations />
                <AnomaliesSection />
              </>
            }
          />
          <Route path="/review" element={<Review />} />
          <Route path="/audit" element={<Audit />} />
        </Route>
      </Route>

      <Route path="/login" element={<Login />} />
      <Route path="*" element={<Navigate to="/overview" replace />} />
    </Routes>
  );
}
