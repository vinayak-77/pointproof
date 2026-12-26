# F5 Best card for a purchase: challenges

### C1. The generated merchant list had five aliases claimed by two merchants

- **Task:** F5 merchant dictionary, 2026-12-17
- **Problem:** the first dictionary had separate entries for "Indian Oil" and "IndianOil", "BPCL" and "Bharat Petroleum", "HPCL" and "Hindustan Petroleum", "IOCL", and "1mg" and "Tata 1mg". Aliases `indianoil`, `iocl`, `bpcl`, `hpcl` and `1mg` each pointed at two merchant keys.
- **Why it was hard:** the categories agreed, so nothing looked wrong in an answer, but spends would be stored under two keys for one merchant, and merchant-specific accelerators ("10x at Demo Mart") would match one key and miss the other.
- **What we tried:** a script counting aliases across entries found all five.
- **Resolution:** removed the duplicate entries, and `MerchantDictionary` now refuses to load if an alias belongs to two merchants (tested by `refusesAnAliasSharedByTwoMerchants`). See D2.
- **Lesson:** a hand-built list needs the same uniqueness checks as a database table; put them in the loader so they run on every build.

### C2. The merged PRs were not on the local main

- **Task:** F5 branch setup, 2026-12-17
- **Problem:** F2, F4 and F3 were merged while F5 was being written on top of the F3 branch. `git fetch -q origin main` still showed the old main (only PR #12), and moving the uncommitted work onto it gave modify/delete conflicts for `AccountPurge.java` and `DbCleaner.java`.
- **Why it was hard:** the quiet fetch had updated only `FETCH_HEAD`, so the files looked deleted on main when they had in fact just been merged.
- **What we tried:** checked each PR's base and merge state with the GitHub API, which showed all three merged into `main`.
- **Resolution:** fetched with an explicit refspec (`+refs/heads/main:refs/remotes/origin/main`), reset the branch to the real main and re-applied the stashed work with no conflicts.
- **Lesson:** after a merge, check `git log origin/main` before moving work onto it; a short fetch can leave the remote-tracking branch behind.

### C3. The Ask form cleared itself after every answer

- **Task:** F5 Ask screen, 2026-12-17
- **Problem:** the browser test "an unknown shop asks for a category" picked a category and compared again, but no answer came: the amount field was empty and its `required` check stopped the submit.
- **Why it was hard:** nothing errored. React 19 resets an uncontrolled form after its `action` finishes, which is right for a sign-up form and wrong for a question you want to adjust.
- **What we tried:** read the page snapshot from the failed test, which showed empty fields after the first answer.
- **Resolution:** the form uses `onSubmit` with `preventDefault` and calls the server action itself, so the purchase stays in the fields. See D10.
- **Lesson:** form actions reset the form by design; use them for forms you submit once.
