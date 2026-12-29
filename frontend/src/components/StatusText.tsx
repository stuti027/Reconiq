type Status = "success" | "warning" | "danger" | "info";

interface StatusTextProps {
  status: Status;
  children: string;
}

export function StatusText({ status, children }: StatusTextProps) {
  return (
    <span className={`status-text status-${status}`}>
      {children}
    </span>
  );
}
