import { getFeaturedProducts } from "./service/home.server";
import HomeView from "./components/HomeView";

export default function HomeFeature() {
  return <HomeView products={getFeaturedProducts()} />;
}
