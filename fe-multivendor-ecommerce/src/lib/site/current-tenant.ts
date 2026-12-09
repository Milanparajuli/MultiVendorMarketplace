/** GET /tenant: the marketplace this site is, and what its plan lets it use. Public. */
export interface CurrentTenant {
  id: string;
  slug: string;
  name: string;
  status: string;
  features: string[];
  /** A quota absent here is unlimited. */
  limits: Record<string, number>;
}

export const CURRENT_TENANT_QUERY_KEY = ["CURRENT_TENANT"] as const;
