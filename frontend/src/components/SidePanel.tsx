import type { ReactNode } from "react";

interface SidePanelProps {
  title: string;
  onClose: () => void;
  children: ReactNode;
}

export function SidePanel({
  title,
  onClose,
  children,
}: SidePanelProps) {
  return (
    <div className="side-panel-overlay">
      <aside className="side-panel">
        <div className="side-panel-header">
          <h2>{title}</h2>
          <button onClick={onClose} aria-label="Close panel">
            {"\u00D7"}
          </button>
        </div>

        <div className="side-panel-content">
          {children}
        </div>
      </aside>
    </div>
  );
}
