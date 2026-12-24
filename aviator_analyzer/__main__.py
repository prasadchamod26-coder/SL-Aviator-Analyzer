"""Interactive local CLI for entering round history."""
from .engine import analyze


def main() -> None:
    print("SL Aviator Analyzer — local history research")
    print("Enter multipliers one per line; 'done' analyzes, 'quit' exits.")
    values: list[float] = []
    while True:
        raw = input("Multiplier> ").strip().lower()
        if raw in {"quit", "exit"}:
            return
        if raw == "done":
            break
        if not raw:
            continue
        try:
            value = float(raw)
            if value < 1 or not (value < float("inf")):
                raise ValueError
            values.append(value)
        except ValueError:
            print("Please enter a valid finite multiplier (1.00 or higher).")
    try:
        report = analyze(values)
    except ValueError as exc:
        print(f"Cannot analyze: {exc}")
        return
    for key, value in report.items():
        print(f"{key}: {value}")


if __name__ == "__main__":
    main()
