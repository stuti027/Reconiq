import { BackendStatus } from "../components/BackendStatus";

export default function Investigations() {
  return (
    <div>
      <h1>Investigations</h1>
      <p>Monitor anomalies and investigate unusual transactions.</p>

      <div className="dashboard-grid">
        <BackendStatus />
      </div>
    </div>
  );
}
