-- « Pour vous » (docs/features-plan.md, section 6; features M4). The recommendations themselves
-- store nothing. This is D13's counter: per day, how many clicks on « Pour vous » cards and on
-- « Annonces similaires » cards, to compare the two. No user, device, address or listing: a day,
-- a surface and a count. Kept 13 months (DataRetentionSweeper).
CREATE TABLE recommendation_click_day (
    day     date        NOT NULL,
    surface varchar(16) NOT NULL,
    clicks  integer     NOT NULL DEFAULT 0,
    PRIMARY KEY (day, surface),
    CONSTRAINT ck_recommendation_click_surface CHECK (surface IN ('FOR_YOU', 'SIMILAR')),
    CONSTRAINT ck_recommendation_click_count CHECK (clicks >= 0)
);
