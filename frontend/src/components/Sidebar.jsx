import { useState } from 'react';

export const plannedMenus = {
  costs: 'Maliyet',
  clients: 'Client',
  services: 'Dış Servis',
  staleness: 'Bayatlama',
  requestRules: 'İstek Şablonu',
  responseRules: 'Yanıt Şablonu',
  wizard: 'Wizard',
};

const items = [
  { id: 'approvals', label: 'Onaylar', icon: <><path d="M9 3h6l1 2h3v16H5V5h3l1-2Z" /><path d="m8 13 3 3 5-6" /></> },
  { id: 'cache', label: 'Okuma/Güncelleme', icon: <><ellipse cx="12" cy="5" rx="8" ry="3" /><path d="M4 5v7c0 4 16 4 16 0V5M4 12v7c0 4 16 4 16 0v-7" /></> },
  { id: 'definitions', label: 'Tanım Ekranları', icon: <><path d="M3 7V4h6l2 3h10v13H3V7Z" /><path d="M7 12h10M7 16h7" /></>, children: [
    { id: 'clients', label: plannedMenus.clients, icon: <><rect x="3" y="3" width="18" height="13" rx="2" /><path d="M8 21h8m-4-5v5M7 8h10M7 12h6" /></> },
    { id: 'services', label: plannedMenus.services, icon: <><rect x="3" y="3" width="18" height="7" rx="2" /><rect x="3" y="14" width="18" height="7" rx="2" /><path d="M7 6.5h.01M7 17.5h.01M11 6.5h6M11 17.5h6" /></> },
    { id: 'cacheRules', label: 'Cacheleme Kuralları', icon: <><path d="M4 6h16M4 12h16M4 18h16" /><circle cx="8" cy="6" r="2" /><circle cx="16" cy="12" r="2" /><circle cx="10" cy="18" r="2" /></>, children: [
      { id: 'staleness', label: plannedMenus.staleness, icon: <><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></> },
      { id: 'requestRules', label: plannedMenus.requestRules, icon: <><path d="M4 12h16m-6-6 6 6-6 6" /></> },
      { id: 'responseRules', label: plannedMenus.responseRules, icon: <><path d="M20 12H4m6-6-6 6 6 6" /></> },
    ] },
  ] },
  { id: 'wizard', label: plannedMenus.wizard, icon: <><path d="m4 20 12-12 4 4L8 24M12 12l4 4" transform="translate(0 -3)" /><path d="M5 3v4M3 5h4M19 3v4M17 5h4M19 17v4M17 19h4" /></> },
  { id: 'costs', label: plannedMenus.costs, icon: <><rect x="5" y="2" width="14" height="20" rx="2" /><path d="M8 6h8M8 11h1m6 0h1M8 15h1m6 0h1M8 19h1m6 0h1" /></> },
  { id: 'ai', label: 'AI Sohbet', icon: <><path d="M21 11a8 8 0 0 1-8 8H7l-4 3V11a9 9 0 0 1 18 0Z" /><path d="M7 10h10M7 14h6" /></> },
];

const containsActive = (item, active) => item.id === active || item.children?.some(child => containsActive(child, active));
function initialGroups(nodes, active) {
  const groups = {};
  for (const item of nodes) {
    if (!item.children) continue;
    groups[item.id] = !!containsActive(item, active);
    Object.assign(groups, initialGroups(item.children, active));
  }
  return groups;
}

export default function Sidebar({ active = 'ai', onNavigate, onLogout, username, disabled = false, available = {} }) {
  const [expanded, setExpanded] = useState(false);
  const [expandedGroups, setExpandedGroups] = useState(() => initialGroups(items, active));
  const hasAccess = Object.values(available).some(Boolean);
  const visibleItem = item => available[item.id] || (plannedMenus[item.id] && hasAccess) || item.children?.some(visibleItem);
  const icon = item => <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{item.icon}</svg>;
  const menuButton = item => <button key={item.id} type="button" className="sidebar-item" disabled={disabled}
    aria-current={item.id === active ? 'page' : undefined}
    onClick={() => { onNavigate(item.id); setExpanded(false); }}>
    {icon(item)}<span>{item.label}</span>
  </button>;
  const renderItem = item => item.children ? <div className="sidebar-group" key={item.id}>
    <button type="button" className="sidebar-item sidebar-group-toggle" disabled={disabled}
      aria-expanded={!!expandedGroups[item.id]} aria-controls={`sidebar-${item.id}`}
      data-active={containsActive(item, active) || undefined}
      onClick={() => setExpandedGroups(groups => ({ ...groups, [item.id]: !groups[item.id] }))}>
      {icon(item)}<span>{item.label}</span>
      <svg className="sidebar-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m9 5 7 7-7 7" /></svg>
    </button>
    <div id={`sidebar-${item.id}`} className="sidebar-submenu" role="group" aria-label={item.label} hidden={!expandedGroups[item.id]}>
      {item.children.filter(visibleItem).map(renderItem)}
    </div>
  </div> : menuButton(item);
  return <aside className="app-sidebar" aria-label="Uygulama menüsü">
    <div className="sidebar-top">
      <div className="sidebar-identity">
        <div className="sidebar-logo" role="img" aria-label="Cacher logosu">
          <span className="sidebar-mark"><svg viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
            <path d="m16 4 12 6-12 6-12-6 12-6ZM4 16l12 6 12-6M4 22l12 6 12-6" />
          </svg></span>
          <span>CACHER<small>Cache Operasyonları</small></span>
        </div>
        {username && <p className="sidebar-welcome"><span>{username}</span>, hoş geldin.</p>}
      </div>
      <button className="sidebar-toggle secondary" type="button" aria-expanded={expanded} aria-controls="sidebar-navigation sidebar-footer" onClick={() => setExpanded(value => !value)}>
        {expanded ? 'Menüyü kapat' : 'Menü'}
      </button>
    </div>
    <nav id="sidebar-navigation" className={expanded ? 'sidebar-navigation is-expanded' : 'sidebar-navigation'} aria-label="Ana menü">
      <span className="sidebar-caption">ÇALIŞMA ALANI</span>
      {items.filter(visibleItem).map(renderItem)}
    </nav>
    <div id="sidebar-footer" className={expanded ? 'sidebar-footer is-expanded' : 'sidebar-footer'}>
      {onLogout && <button type="button" className="sidebar-item sidebar-logout" onClick={onLogout}>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M9 4H4v16h5M10 12h11m-4-4 4 4-4 4" />
        </svg>
        <span>Çıkış yap</span>
      </button>}
    </div>
  </aside>;
}
