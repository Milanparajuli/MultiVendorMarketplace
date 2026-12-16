--liquibase formatted sql

--changeset mvm:tenant-platform-004 splitStatements:false
-- Features that existed before they could be switched: every plan gets them, so no marketplace loses anything.
-- The super-admin can take them out of a plan, or off for one marketplace, afterwards.
insert into plan_features (plan_id, feature)
select p.id, f
from plans p
cross join unnest(array ['REVIEWS', 'PRODUCT_QUESTIONS', 'SPONSORED_PRODUCTS', 'PRODUCT_IMPORT', 'RECOMMENDATIONS',
                         'BACK_IN_STOCK_ALERTS', 'CART_REMINDERS']) as f
on conflict do nothing;
