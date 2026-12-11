# VelocityWhitelist

Velocity プロキシにホワイトリスト機能を追加するプラグインです（Velocity 4.3.x / Java 25）。

## ビルド

```bash
./gradlew build
```

`build/libs/VelocityWhitelist-<version>.jar` を Velocity の `plugins/` に配置します（`-plain.jar` は依存を含まないため使用しません）。

## コマンド（権限: `velocitywhitelist.command`、エイリアス `/vwhitelist`）

| コマンド | 説明 |
|---|---|
| `/vwl add <player>` | プレイヤーを許可 |
| `/vwl remove <player\|uuid>` | 許可を取り消し |
| `/vwl list` | 許可プレイヤー一覧（`*` は UUID 未確定） |
| `/vwl on` / `/vwl off` | ホワイトリストの有効化 / 無効化 |
| `/vwl status` | 有効状態の表示 |
| `/vwl reload` | `whitelist.json` を再読み込み |

`velocitywhitelist.bypass` 権限を持つプレイヤーは常に接続できます。

## 設定 `plugins/velocitywhitelist/whitelist.json`

```json
{
  "enabled": false,
  "kickMessage": "<red>You are not whitelisted on this server.</red>",
  "players": [ { "name": "Notch", "uuid": "069a79f4-44e9-4726-a5be-fca90e38aaf5" } ]
}
```

`kickMessage` は MiniMessage 形式です。

## Mojang API のフォールバック

1. 接続中のプレイヤーならその UUID を使用（API 呼び出しなし）
2. `api.mojang.com` → 失敗時 `api.minecraftservices.com` の順に問い合わせ（タイムアウト 5 秒、429 時は Retry-After の間そのエンドポイントを休止、成功結果は 1 時間キャッシュ）
3. すべて失敗した場合は名前だけで登録し（UUID 未確定）、初回ログイン時に Velocity が認証した UUID で確定。15 分ごとにも再解決を試行

ログイン判定は Velocity が認証済みの UUID で行うため、接続時に API は呼びません。
オフラインモードのプロキシでは名前で登録し、初回ログイン時に UUID を確定します。
