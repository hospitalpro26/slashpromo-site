# Slashview 172 · TOACS MCQ revision

## Behaviour

TOACS at Your Tips MCQs use the same revision workflow in all four existing banks: Neurology (120 questions, 9 stations), Infectious Diseases (114 questions, 6 stations), Nephrology (100 questions, 6 stations), and Clinical Emergencies & Poisoning (120 questions, 12 stations). The 454 questions and answer keys are unchanged.

Opening a bank or station offers All questions, Previous wrong questions, and Important questions, with a separate option to resume an unfinished review. The last question opens results; moving between stations in an all-question session also offers station results. Results distinguish correct, wrong and unanswered questions and link mistakes to the selected answer, correct answer and explanation.

Important reuses existing saved-question markers. A correct answer removes an item from future wrong-only practice; it does not remove its Important marker. Wrong-only and Important practice use a fixed question queue, hide previous answers for a fresh attempt, and preserve prior results until a new answer is submitted. Starting or abandoning a retry does not erase a mistake. Review position is stored separately from the ordinary all-question position.

Existing account, exam, section, export and offline access rules remain in force. This is local study progress on the current installation; cross-device progress synchronization is outside this release. The iPhone web app retains its existing vault/session persistence and sign-out behaviour.

## Validation

Android tests cover legacy answer/marker preservation, fixed queues, cancelled retries, Important toggles, account and bank separation, unanswered questions, malformed session data and every existing station scope. UI tests cover station results, linked explanations, offline reopening, stale controls and revoked MCQ access. The normal signed-release workflow runs the complete Android unit suite before publishing the APK.

The paired iPhone web update has automated coverage of the four actual banks and all 33 station boundaries, with mobile browser checks against synthetic local accounts. Public shell caching remains separate from protected question packs; existing bank bytes and catalog are preserved.
