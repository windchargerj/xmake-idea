# Vendored ANTLR IntelliJ Adaptor

The classes under `org.antlr.intellij.adaptor` in this directory are vendored from
https://github.com/antlr/antlr4-intellij-adaptor at tag `0.1` (BSD 3-Clause,
Copyright Terence Parr and Sam Harwell). Version 0.1 is binary-incompatible with
IntelliJ Platform 2026.2, where `WriteCommandAction` became final, and no fixed
release is published to Maven Central.

Local modifications:
- `psi/Trees.replacePsiFileFromText` uses the `WriteCommandAction.runWriteCommandAction`
  factory instead of subclassing the now-final `WriteCommandAction` (fix taken from
  upstream tag `0.2.0`).
- `psi/ANTLRPsiNode` and `psi/ANTLRPsiLeafNode` drop the `getContext()` overrides and
  with them the `SymtabUtils`/`ScopeNode` symbol-table machinery, which this plugin
  does not use (its PSI implements no `ScopeNode`, so the overrides always returned
  null).
