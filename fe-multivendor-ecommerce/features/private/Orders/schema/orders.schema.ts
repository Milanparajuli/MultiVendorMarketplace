import { z } from "zod";

export const cancelOrderSchema = z.object({ reason: z.string().min(1) });
export type CancelOrderValues = z.infer<typeof cancelOrderSchema>;
