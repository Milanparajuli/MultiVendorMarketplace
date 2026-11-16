import { Link } from "@/i18n/navigation";
import { privateRoutePath, publicRoutePath } from "@/router";

export default function AccountPage() {
  return <section className="section"><Link className="text-link" href={publicRoutePath.home}>← Back to shop</Link><p className="eyebrow">Your space</p><h1>Hello,<br /><em>Alex.</em></h1><nav><Link href={privateRoutePath.orders}>Orders</Link><Link href={privateRoutePath.wishlist}>Saved pieces</Link></nav></section>;
}
