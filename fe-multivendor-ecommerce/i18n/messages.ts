import enHome from "@/features/public/Home/messages/en.json";
import neHome from "@/features/public/Home/messages/ne.json";
import enCommon from "./common/en.json";
import neCommon from "./common/ne.json";
import enAuth from "@/features/public/Auth/messages/en.json";
import neAuth from "@/features/public/Auth/messages/ne.json";
import enOrders from "@/features/private/Orders/messages/en.json";
import neOrders from "@/features/private/Orders/messages/ne.json";

export const messages = {
  en: { common: enCommon, home: enHome, auth: enAuth, orders: enOrders },
  ne: { common: neCommon, home: neHome, auth: neAuth, orders: neOrders },
};
