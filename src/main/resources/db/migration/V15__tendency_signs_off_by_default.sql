-- New Fächer show tendencies as 2,3 until a teacher turns on "2-"; existing Fächer keep their choice.
ALTER TABLE subject ALTER COLUMN tendency_signs SET DEFAULT FALSE;
