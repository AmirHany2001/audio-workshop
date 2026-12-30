-- The syllables of a finished melody with their times, so the page can show which one is playing (karaoke).
-- They are part of the lyrics, so they go when the clip goes.
ALTER TABLE melodies ADD COLUMN words TEXT;

CREATE FUNCTION melodies_forget_words() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  NEW.words := NULL;
  RETURN NEW;
END $$;

-- Also fires when the foreign key sets clip_id to NULL because the clip's row was deleted.
CREATE TRIGGER melodies_forget_words BEFORE UPDATE OF clip_id ON melodies
  FOR EACH ROW WHEN (NEW.clip_id IS NULL) EXECUTE FUNCTION melodies_forget_words();
