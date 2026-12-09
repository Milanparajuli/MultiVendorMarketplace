export interface NavItem {
  title: string;
  href: string;
  /** A rendered icon (<Store />): elements can be sent from a server layout to the client sidebar; components cannot. */
  icon: React.ReactNode;
  /** Active only on exactly this path (for an area's overview), not on its sub-pages. */
  exact?: boolean;
}

export interface NavGroup {
  label: string;
  items: NavItem[];
}

export interface NavBrand {
  name: string;
  subtitle: string;
}
