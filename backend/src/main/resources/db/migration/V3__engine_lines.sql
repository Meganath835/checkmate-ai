-- Top engine candidate lines (MultiPV 3) per move, so the UI can show and replay alternatives.
-- Format: "cp;mate;uci uci ..." per line, lines separated by "|" (White's point of view).
alter table move_evaluation add column engine_lines text;
