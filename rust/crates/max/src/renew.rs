//! Changes a list on the screen only where something is new. A list that is made again builds every line again, and that
//! holds up whatever moves.

use slint::{Model, ModelRc, VecModel};

/// Turns what a list shows into these lines. Lines at the same place take over from each other.
pub fn renew<T: Clone + PartialEq + 'static>(shown: ModelRc<T>, new: Vec<T>) -> ModelRc<T> {
    let Some(lines) = shown.as_any().downcast_ref::<VecModel<T>>() else {
        return ModelRc::new(VecModel::from(new));
    };
    while lines.row_count() > new.len() {
        lines.remove(lines.row_count() - 1);
    }
    for (at, line) in new.into_iter().enumerate() {
        match lines.row_data(at) {
            None => lines.push(line),
            Some(old) if old != line => lines.set_row_data(at, line),
            Some(_) => {}
        }
    }
    shown
}

/// Turns the model into `new` with as few steps as it takes. `keys` name what is in the model now, and then the new lines.
pub fn turn_into<T, K>(model: &VecModel<T>, keys: &mut Vec<K>, new: Vec<(K, T)>)
where
    T: Clone + PartialEq + 'static,
    K: Clone + PartialEq,
{
    let count = new.len();
    if keys.len() != model.row_count() {
        // Something else has filled it.
        *keys = new.iter().map(|(key, _)| key.clone()).collect();
        return model.set_vec(new.into_iter().map(|(_, line)| line).collect::<Vec<_>>());
    }
    for at in (0..keys.len()).rev() {
        if !new.iter().any(|(key, _)| *key == keys[at]) {
            keys.remove(at);
            model.remove(at);
        }
    }
    for (at, (key, line)) in new.into_iter().enumerate() {
        if keys.get(at) != Some(&key) {
            if let Some(later) = keys.iter().skip(at).position(|old| *old == key) {
                keys.remove(at + later);
                model.remove(at + later);
            }
            keys.insert(at, key);
            model.insert(at, line);
        } else if model.row_data(at).as_ref() != Some(&line) {
            model.set_row_data(at, line);
        }
    }
    // The same key can have been there more than once.
    keys.truncate(count);
    while model.row_count() > keys.len() {
        model.remove(model.row_count() - 1);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_list_stays_the_same_one_while_its_lines_change() {
        let shown = renew(ModelRc::default(), vec![1, 2, 3]);
        for wanted in [vec![1, 5, 3], vec![1], vec![], vec![4, 4]] {
            let now = renew(shown.clone(), wanted.clone());
            assert_eq!(now, shown);
            assert_eq!(now.iter().collect::<Vec<_>>(), wanted);
        }
    }

    #[test]
    fn lines_come_go_and_move() {
        let (model, mut keys) = (VecModel::default(), Vec::new());
        for wanted in ["abc", "axbc", "xbc", "cbx", "", "ab", "dabe", "ed", "eed", "ede"] {
            let new: Vec<(char, (char, usize))> =
                wanted.chars().enumerate().map(|(at, name)| (name, (name, at))).collect();
            turn_into(&model, &mut keys, new.clone());
            assert_eq!(model.iter().collect::<Vec<_>>(), new.iter().map(|(_, line)| *line).collect::<Vec<_>>());
            assert_eq!(keys.iter().collect::<String>(), wanted);
        }
    }
}
