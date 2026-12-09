/**
 * The seller agreement version applicants accept. It must match the backend's VENDOR_AGREEMENT_VERSION;
 * set NEXT_PUBLIC_VENDOR_AGREEMENT_VERSION when that changes.
 */
export const VENDOR_AGREEMENT_VERSION = process.env.NEXT_PUBLIC_VENDOR_AGREEMENT_VERSION ?? "2026-11";
