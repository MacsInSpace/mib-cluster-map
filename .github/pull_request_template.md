<!-- Thanks for the pull request. The rules it is checked against are in
CONTRIBUTING.md, "Rules for every pull request". -->

**What it does, and for which cars:**

**Tested on:** make, firmware train (`MHI2_...`), what you did on the car (map up, route, phone unplugged and back), and the log lines that show it.

**Checklist** ([rules](https://github.com/MacsInSpace/mib2h-cluster-map/blob/main/CONTRIBUTING.md#rules-for-every-pull-request)):
- [ ] Nothing is written to the unit before the checks and the backup (rule 1)
- [ ] The uninstall removes everything this adds (rule 2)
- [ ] No `printf`, `tr`, `cmp`, `diff`, `seq`, `cut`, `sort`; no `mkdir` or `rename` in `/tmp`, scripts or C; no `/fs/sda0` as the only path (rules 3, 4)
- [ ] Every new `/tmp` log has a size cap and is listed in `LOGS_CAPPED` (rule 5)
- [ ] No addresses, caller names, phone numbers, VINs or IMSIs in logs or commits; new collected files are redacted (rule 6)
- [ ] Off by default; the settings page is installed only by its green menu switch (rule 7)
- [ ] No firmware files or classes taken from them; no build output (rule 9)
- [ ] Any frame size offered to a phone is even (rule 12)
- [ ] New `train` lines in `profiles.conf` have no `_1`/`_2` suffix (rule 13)
- [ ] The jars in `thirdparty/` are untouched, and `.gitignore` doesn't ignore `*.jar` (rule 14)
- [ ] Nothing every mode needs runs only on the ACK thread; with focus control it isn't started (rule 15)
- [ ] A refused picture never shows the stock map and then the phone's map again; `tests/nvss_refused_test.c` passes (rule 17)
- [ ] A new `event=` log line has a row in `docs/log_meanings.tsv` and `docs/Logs.md` is regenerated (rule 18)
- [ ] A new switch or setting says when it counts (phone connection, at once, reboot, install), as a car log shows (rule 19)
- [ ] A new switch, setting or menu screen is on `docs/Settings.md` and on the settings page (or in `GREEN_ONLY` with a reason); a page row works from the page, no grey rows; Android Auto and CarPlay are treated alike; `tools/menu_docs_check.py` passes (rule 20)
- [ ] Anything that differed between firmwares is written above: which trains, what, how you noticed (rule 21)
- [ ] `sh tests/regression_guards.sh`, both linters and `./build_local.sh simtest` pass
