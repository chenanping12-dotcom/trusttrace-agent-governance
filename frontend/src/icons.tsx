import React from 'react';
type Props = { size?: number; className?: string };
const paths: Record<string, React.ReactNode> = {
  Activity: <><path d="M22 12h-4l-3 9L9 3l-3 9H2" /></>, AlertTriangle: <><path d="m10.3 3.9-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.7-3.1l-8-14a2 2 0 0 0-3.4 0Z"/><path d="M12 9v4m0 4h.01"/></>,
  ArrowRight: <><path d="M5 12h14m-7-7 7 7-7 7"/></>, Bot: <><rect x="4" y="7" width="16" height="13" rx="3"/><path d="M12 3v4m-4 5h.01M16 12h.01M9 16h6"/><path d="M2 12h2m16 0h2"/></>, Check: <path d="m5 12 4 4L19 6"/>, ChevronRight: <path d="m9 18 6-6-6-6"/>, Clock3: <><circle cx="12" cy="12" r="10"/><path d="M12 6v6l4 2"/></>,
  FileCheck2: <><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6m-12 5 2 2 4-4"/></>, Fingerprint: <><path d="M12 11a2 2 0 0 0-2 2c0 3-.5 5-1.5 7M14 13c0 3-.2 6-1 9m5-10v2a21 21 0 0 1-1 6M8 16c-.2 1.4-.6 2.6-1.2 3.8M4 13a8 8 0 1 1 16 0v1"/><path d="M6 13a6 6 0 1 1 12 0"/></>,
  Gauge: <><path d="m12 14 4-4"/><path d="M20.2 15A9 9 0 1 0 3.8 15"/><path d="M3 18h18"/><circle cx="12" cy="14" r="1"/></>, GitBranch: <><circle cx="6" cy="3" r="2"/><circle cx="6" cy="21" r="2"/><circle cx="18" cy="6" r="2"/><path d="M6 5v14m12-11a6 6 0 0 1-6 6H6"/></>, LayoutDashboard: <><rect x="3" y="3" width="7" height="9" rx="1"/><rect x="14" y="3" width="7" height="5" rx="1"/><rect x="14" y="12" width="7" height="9" rx="1"/><rect x="3" y="16" width="7" height="5" rx="1"/></>,
  ListChecks: <><path d="m3 6 2 2 4-4m4 2h8M3 13l2 2 4-4m4 2h8M3 20l2 2 4-4m4 2h8"/></>, Menu: <><path d="M4 6h16M4 12h16M4 18h16"/></>, RefreshCw: <><path d="M20 7v5h-5M4 17v-5h5"/><path d="M5.6 9A7 7 0 0 1 18 6l2 6M4 12l2 6a7 7 0 0 0 12.4-3"/></>, Search: <><circle cx="11" cy="11" r="7"/><path d="m20 20-4-4"/></>,
  ShieldAlert: <><path d="M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11Z"/><path d="M12 8v4m0 4h.01"/></>, ShieldCheck: <><path d="M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11Z"/><path d="m9 12 2 2 4-4"/></>, SlidersHorizontal: <><path d="M4 21v-7m0-4V3m8 18v-9m0-4V3m8 18v-5m0-4V3M2 14h4m4-6h4m4 8h4"/></>, X: <><path d="m18 6-12 12M6 6l12 12"/></>, XCircle: <><circle cx="12" cy="12" r="10"/><path d="m15 9-6 6m0-6 6 6"/></>
};
function Icon({ name, size = 18, className = '' }: Props & { name: string }) { return <svg className={className} width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{paths[name]}</svg>; }
export const Activity = (props: Props) => <Icon name="Activity" {...props}/>;
export const AlertTriangle = (props: Props) => <Icon name="AlertTriangle" {...props}/>;
export const ArrowRight = (props: Props) => <Icon name="ArrowRight" {...props}/>;
export const Bot = (props: Props) => <Icon name="Bot" {...props}/>;
export const Check = (props: Props) => <Icon name="Check" {...props}/>;
export const ChevronRight = (props: Props) => <Icon name="ChevronRight" {...props}/>;
export const Clock3 = (props: Props) => <Icon name="Clock3" {...props}/>;
export const FileCheck2 = (props: Props) => <Icon name="FileCheck2" {...props}/>;
export const Fingerprint = (props: Props) => <Icon name="Fingerprint" {...props}/>;
export const Gauge = (props: Props) => <Icon name="Gauge" {...props}/>;
export const GitBranch = (props: Props) => <Icon name="GitBranch" {...props}/>;
export const LayoutDashboard = (props: Props) => <Icon name="LayoutDashboard" {...props}/>;
export const ListChecks = (props: Props) => <Icon name="ListChecks" {...props}/>;
export const Menu = (props: Props) => <Icon name="Menu" {...props}/>;
export const RefreshCw = (props: Props) => <Icon name="RefreshCw" {...props}/>;
export const Search = (props: Props) => <Icon name="Search" {...props}/>;
export const ShieldAlert = (props: Props) => <Icon name="ShieldAlert" {...props}/>;
export const ShieldCheck = (props: Props) => <Icon name="ShieldCheck" {...props}/>;
export const SlidersHorizontal = (props: Props) => <Icon name="SlidersHorizontal" {...props}/>;
export const X = (props: Props) => <Icon name="X" {...props}/>;
export const XCircle = (props: Props) => <Icon name="XCircle" {...props}/>;
