import { z } from "zod";

export const homeProductKeySchema = z.enum(["chair", "ceramics", "tote", "lamp"]);
