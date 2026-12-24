"""Safe AST-based calculator tool (LOW risk)."""

from __future__ import annotations

import ast
import math
import operator
from typing import Any

_BIN_OPS = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
    ast.FloorDiv: operator.floordiv,
    ast.Mod: operator.mod,
    ast.Pow: operator.pow,
}

_UNARY_OPS = {
    ast.UAdd: operator.pos,
    ast.USub: operator.neg,
}

_SAFE_FUNCS = {
    "sqrt": math.sqrt,
    "abs": abs,
    "round": round,
    "floor": math.floor,
    "ceil": math.ceil,
    "sin": math.sin,
    "cos": math.cos,
    "tan": math.tan,
    "log": math.log,
    "log10": math.log10,
    "exp": math.exp,
    "pow": math.pow,
    "min": min,
    "max": max,
}

_SAFE_CONSTS = {
    "pi": math.pi,
    "e": math.e,
    "tau": math.tau,
}


def _eval_node(node: ast.AST) -> float | int:
    if isinstance(node, ast.Expression):
        return _eval_node(node.body)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
        return node.value
    if isinstance(node, ast.Name) and node.id in _SAFE_CONSTS:
        return _SAFE_CONSTS[node.id]
    if isinstance(node, ast.BinOp) and type(node.op) in _BIN_OPS:
        left = _eval_node(node.left)
        right = _eval_node(node.right)
        if isinstance(node.op, ast.Pow) and abs(right) > 1000:
            raise ValueError("Exponent exceeds safe limit (1000).")
        return _BIN_OPS[type(node.op)](left, right)
    if isinstance(node, ast.UnaryOp) and type(node.op) in _UNARY_OPS:
        return _UNARY_OPS[type(node.op)](_eval_node(node.operand))
    if isinstance(node, ast.Call) and isinstance(node.func, ast.Name):
        fn_name = node.func.id
        if fn_name not in _SAFE_FUNCS:
            raise ValueError(f"Unsupported function: {fn_name}")
        args = [_eval_node(a) for a in node.args]
        return _SAFE_FUNCS[fn_name](*args)
    raise ValueError("Unsupported or unsafe mathematical expression.")


def evaluate_expression(args: dict[str, Any]) -> dict[str, Any]:
    expr = str(args.get("expression", "")).strip()
    if not expr:
        raise ValueError("Missing 'expression' parameter.")
    if len(expr) > 200:
        raise ValueError("Expression is too long (max 200 characters).")
    normalized = expr.replace("^", "**").replace("×", "*").replace("÷", "/")
    try:
        tree = ast.parse(normalized, mode="eval")
        value = _eval_node(tree)
    except ZeroDivisionError as exc:
        raise ValueError("Division by zero is undefined.") from exc
    except (SyntaxError, TypeError, ValueError) as exc:
        raise ValueError(f"Could not evaluate '{expr}': {exc}") from exc

    formatted = int(value) if isinstance(value, float) and value.is_integer() and abs(value) < 1e15 else round(value, 10) if isinstance(value, float) else value
    return {
        "expression": expr,
        "result": formatted,
        "display": f"{expr} = {formatted}",
    }
