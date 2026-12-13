# Explainers

One file per roadmap feature (`F<N>-<feature-slug>.md`), written when the feature's tasks are done. It explains **how the feature works**: flows, code and the reasons behind it, so Vinayak can walk through it in an interview without reading every file.

Decision logs (`docs/decisions/`) say what was chosen and why; challenges (`docs/challenges/`) say what went wrong. The explainer ties them together into one readable walkthrough and links to both.

## Structure (every explainer)

1. **Header:** the tasks covered, code locations, links to the plan, decisions and challenges.
2. **Bundle table:** related tasks grouped into 2 to 5 bundles, in the order data flows through them, each with the question it answers.
3. **Big picture:** what the feature does for the user, and one Mermaid diagram of how data flows through it.
4. **One section per bundle:**
   - the files and tasks it covers
   - why it exists (the problem it solves)
   - how it works, with short real code excerpts from the repo (never invented code), tables for data shapes and a Mermaid diagram for any non-trivial flow
   - the key decisions, by number (D<n>), and challenges (C<n>) in context
5. **At least one worked example** traced step by step through the real code, with real values from the tests.
6. **How it is tested:** each test class and what it pins down, and how to run the tests.
7. **Questions to be ready for:** 4 to 6 interview questions with short answers.

## Rules

- Write from the code as merged, not from the plan. Where the code differs from the plan, explain the code.
- Plain English; explain any term a backend engineer new to this area would not know.
- Mermaid diagrams only (GitHub renders them); no images.
- Update the explainer in the same PR when a later task changes the feature.
