# NebulaTierlist

Лидерборд PvP-сервера Minecraft.

## Структура проекта

- `site/` — сайт и его оформление
- `plugin/` — Paper-плагин с меню выбора PvP-режима и очередью игроков
- `data-example/` — демонстрационные данные

Сайт читает публичные данные лидерборда из Supabase. Если таблица пустая или
недоступна, отображаются демонстрационные игроки. Paper-плагин может отправлять
результаты напрямую в Supabase по серверному ключу; настройка описана в
[`plugin/README.md`](plugin/README.md).

Инструкции по сборке и настройке плагина находятся в [`plugin/README.md`](plugin/README.md).

## Как посмотреть сайт

1. Установите Python, если он ещё не установлен.
2. Откройте терминал в папке проекта и запустите:

   ```sh
   python3 -m http.server 8000
   ```

3. Откройте в браузере <http://localhost:8000/site/>.

Сервер нужен, чтобы браузер мог прочитать JSON-файл с примерами из `data-example/`.
Нажмите «Сейчас» или «За всё время», чтобы переключить список игроков.

## Подключение таблицы Supabase

Сайт читает таблицу `public.leaderboard` только через публичный ключ. Если
таблицы ещё нет, в Supabase откройте **SQL Editor** и выполните:

```sql
create table if not exists public.leaderboard (
  nickname text not null,
  period text not null check (period in ('now', 'all')),
  points numeric not null default 0,
  crystal text not null default '-',
  sword text not null default '-',
  anchor text not null default '-',
  pot text not null default '-',
  uhc text not null default '-',
  shield text not null default '-',
  pearl text not null default '-',
  mace text not null default '-',
  axe text not null default '-',
  spear text not null default '-',
  primary key (nickname, period)
);

alter table public.leaderboard enable row level security;

grant select on public.leaderboard to anon;

create policy "Public can read leaderboard"
on public.leaderboard
for select
to anon
using (true);
```

Этот доступ разрешает посетителям сайта только чтение. Не добавляйте публичные
права или политики на `INSERT`, `UPDATE` или `DELETE`. Сайт автоматически
показывает примеры, если таблица пустая или недоступна.
Пока в отправляемых строках `points` равен `0`, а все уровни режимов — `-`.
Формулу очков и рангов нужно определить отдельно.
