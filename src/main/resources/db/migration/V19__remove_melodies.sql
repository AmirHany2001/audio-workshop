-- The melody feature was removed. V17 and V18 stay, because applied migrations are never edited or deleted.
-- Clips that were made from melodies are ordinary clips and are kept.
DROP TABLE melodies;
DROP FUNCTION melodies_forget_words();
ALTER TABLE users DROP COLUMN daily_melodies_override;
