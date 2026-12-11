# Agent profiles

Each role has its own `AGENTS.md` defining its responsibility, allowed inputs, boundaries, and completion criteria. The runtime should load the relevant profile explicitly; do not assume the model discovers it automatically.

Agents receive confirmed requirements only, except the requirement-gatherer, which is responsible for turning the user's initial prompt into that confirmed input.
